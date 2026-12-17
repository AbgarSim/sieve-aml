package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.audit.ScreeningAuditEmitter;
import dev.sieve.core.audit.ScreeningAuditEvent;
import dev.sieve.core.crypto.WalletLookup;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningCriteria;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.match.IdentifierLookup;
import dev.sieve.server.ServerConfig;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.audit.AuditRecorder.Screening;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisions;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Handles POST /api/v1/screen — the hot path, optimized for minimum latency. */
public final class ScreeningHandler {

    private static final Logger log = LoggerFactory.getLogger(ScreeningHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";

    private final MatchEngine matchEngine;
    private final EntityIndex entityIndex;
    private final ObjectMapper objectMapper;
    private final ServerConfig config;

    /** Who asks, stored in the audit trail; the same header as the Spring server. */
    public static final String ACTOR_HEADER = "X-Sieve-Actor";

    /** The caller's customer or case id, stored in the audit trail. */
    public static final String REFERENCE_HEADER = "X-Sieve-Reference";

    private final ScreeningAuditEmitter auditEmitter;
    private AuditRecorder recorder;
    private AlertDecisions decisions;
    private final IdentifierLookup identifierLookup = new IdentifierLookup();
    private volatile DeduplicationIndex resolution;

    public ScreeningHandler(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            ObjectMapper objectMapper,
            ServerConfig config,
            ScreeningAuditEmitter auditEmitter) {
        this.matchEngine = matchEngine;
        this.entityIndex = entityIndex;
        this.objectMapper = objectMapper;
        this.config = config;
        this.auditEmitter = auditEmitter;
    }

    /**
     * Adds each result's resolved entity id and the same party's other listings to responses.
     *
     * @param resolution the resolved entities
     * @return this handler
     */
    public ScreeningHandler withResolution(DeduplicationIndex resolution) {
        this.resolution = resolution;
        return this;
    }

    /**
     * Stores every screening in the audit trail, as the Spring server does, and answers with its
     * {@code auditId}.
     *
     * @param recorder the audit recorder, or {@code null} to keep only the log line
     * @return this handler
     */
    public ScreeningHandler withAudit(AuditRecorder recorder) {
        this.recorder = recorder;
        return this;
    }

    /**
     * Marks hits with the decisions in force for the customer named in {@code X-Sieve-Reference},
     * and adds {@code openMatches}, as the Spring server does.
     *
     * @param decisions the alert decisions, or {@code null} to leave responses unmarked
     * @return this handler
     */
    public ScreeningHandler withDecisions(AlertDecisions decisions) {
        this.decisions = decisions;
        return this;
    }

    /**
     * Puts the decision in force on each result and counts the results that still alert. Does
     * nothing without a reference or when decisions are off or cannot be read.
     */
    private void markDecisions(
            Optional<Map<String, AlertDecision>> inForce,
            List<MatchResult> results,
            List<Map<String, Object>> resultMaps,
            Map<String, Object> response) {
        if (inForce.isEmpty()) {
            return;
        }
        int open = 0;
        for (int i = 0; i < resultMaps.size(); i++) {
            AlertDecisions.HitMark m =
                    i < results.size()
                            ? AlertDecisions.markOf(inForce.get(), results.get(i).entity())
                            : null;
            if (m == null) {
                open++;
                continue;
            }
            AlertDecision d = m.decision();
            Map<String, Object> decision = new java.util.LinkedHashMap<>();
            decision.put("id", d.id());
            decision.put("decision", d.decision());
            decision.put("decidedBy", d.decidedBy());
            decision.put("decidedAt", d.decidedAt());
            decision.put("note", d.note());
            decision.put("recordChanged", m.recordChanged());
            resultMaps.get(i).put("decision", decision);
            if (m.open()) {
                open++;
            }
        }
        response.put("openMatches", open);
    }

    private Optional<Map<String, AlertDecision>> inForce(Caller caller) {
        return decisions == null ? Optional.empty() : decisions.forMarking(caller.reference());
    }

    private static Caller caller(RoutingContext ctx) {
        return new Caller(
                ctx.request().getHeader(ACTOR_HEADER), ctx.request().getHeader(REFERENCE_HEADER));
    }

    /**
     * Screens one name. Matching runs on a worker thread, not the event loop, so that requests are
     * screened in parallel and a slow screening does not hold up other requests.
     */
    public void handle(RoutingContext ctx) {
        byte[] requestBody = ctx.body().buffer().getBytes();
        Caller caller = caller(ctx);
        respond(ctx, () -> screen(requestBody, caller), "Screening request failed");
    }

    /** Screens identifier values alone, on a worker thread: an exact match scores 1.0. */
    public void handleIdentifier(RoutingContext ctx) {
        byte[] requestBody = ctx.body().buffer().getBytes();
        Caller caller = caller(ctx);
        respond(
                ctx,
                () -> screenIdentifiers(requestBody, caller),
                "Identifier screening request failed");
    }

    /**
     * Screens a wallet address on a worker thread: an exact match, after per-chain normalisation,
     * against the crypto addresses on the loaded lists, with the records each list links the wallet
     * to. Same request and response fields as the Spring server.
     */
    public void handleWallet(RoutingContext ctx) {
        byte[] requestBody = ctx.body().buffer().getBytes();
        Caller caller = caller(ctx);
        respond(ctx, () -> screenWallet(requestBody, caller), "Wallet screening request failed");
    }

    /** Screens a batch of names on a worker thread, as {@link #handle} does for one. */
    public void handleBatch(RoutingContext ctx) {
        byte[] requestBody = ctx.body().buffer().getBytes();
        Caller caller = caller(ctx);
        respond(ctx, () -> screenBatch(requestBody, caller), "Batch screening request failed");
    }

    private void respond(RoutingContext ctx, Callable<Reply> work, String failure) {
        ctx.vertx()
                .executeBlocking(work, false)
                .onSuccess(
                        reply ->
                                ctx.response()
                                        .setStatusCode(reply.status())
                                        .putHeader("content-type", CONTENT_TYPE_JSON)
                                        .putHeader(
                                                "content-length",
                                                String.valueOf(reply.body().length))
                                        .end(Buffer.buffer(reply.body())))
                .onFailure(
                        e -> {
                            log.error(failure, e);
                            String message = String.valueOf(e.getMessage()).replace("\"", "'");
                            ctx.response()
                                    .setStatusCode(500)
                                    .putHeader("content-type", CONTENT_TYPE_JSON)
                                    .end("{\"error\":\"" + message + "\"}");
                        });
    }

    private record Reply(int status, byte[] body) {
        static Reply error(String message) {
            return new Reply(
                    400, ("{\"error\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8));
        }
    }

    private Reply screen(byte[] requestBody, Caller caller) throws IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);

        String name = (String) body.get("name");
        if (name == null || name.isBlank()) {
            return Reply.error("name is required");
        }

        double threshold = config.defaultThreshold();
        if (body.containsKey("threshold")) {
            threshold = ((Number) body.get("threshold")).doubleValue();
        }

        ScreeningRequest request;
        try {
            request = nameRequest(body, threshold);
        } catch (IllegalArgumentException | ClassCastException e) {
            return Reply.error(String.valueOf(e.getMessage()).replace("\"", "'"));
        }
        long startNanos = System.nanoTime();
        List<MatchResult> results = matchEngine.screen(request, entityIndex);
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;

        // Build response directly — no intermediate DTO allocation
        int limit = Math.min(results.size(), config.maxResults());
        List<Map<String, Object>> resultMaps = new java.util.ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            resultMaps.add(toMatchMap(results.get(i)));
        }

        Instant now = Instant.now();
        Map<String, Object> response = new HashMap<>(4);
        response.put("query", name);
        response.put("totalMatches", resultMaps.size());
        response.put("screenedAt", now);
        response.put("results", resultMaps);

        emitAuditEvent(name, threshold, results, now, durationMs);
        if (recorder != null) {
            recorder.record(
                            "NAME",
                            caller,
                            new Screening(
                                    name, body, threshold, results.subList(0, limit), durationMs))
                    .ifPresent(id -> response.put("auditId", id));
        }
        markDecisions(inForce(caller), results, resultMaps, response);

        return new Reply(200, objectMapper.writeValueAsBytes(response));
    }

    /**
     * The engine request for a name screening body: {@code name}, {@code entityType}, {@code
     * sources}, the criteria fields and {@code topics}. Also used to re-run stored screenings.
     *
     * @param body the request body
     * @param threshold the threshold to screen at
     * @return the request
     * @throws IllegalArgumentException when a field holds a value that cannot be read
     * @throws ClassCastException when a field has the wrong JSON type
     */
    @SuppressWarnings("unchecked")
    public static ScreeningRequest nameRequest(Map<String, Object> body, double threshold) {
        String name = (String) body.get("name");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        Optional<EntityType> entityType =
                body.get("entityType") == null
                        ? Optional.empty()
                        : Optional.of(EntityType.fromString((String) body.get("entityType")));
        Optional<Set<ListSource>> sources =
                body.get("sources") == null
                        ? Optional.empty()
                        : Optional.of(
                                ((List<String>) body.get("sources"))
                                        .stream()
                                                .map(ListSource::fromString)
                                                .collect(Collectors.toSet()));
        return new ScreeningRequest(
                name, entityType, sources, threshold, criteria(body), topics(body));
    }

    private Reply screenBatch(byte[] requestBody, Caller caller) throws IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("requests");
        if (items == null || items.isEmpty()) {
            return Reply.error("requests array is required and must not be empty");
        }

        int maxBatchSize = config.maxBatchSize();
        if (items.size() > maxBatchSize) {
            return Reply.error("batch size exceeds maximum of " + maxBatchSize);
        }

        List<Map<String, Object>> batchResults = new java.util.ArrayList<>(items.size());
        List<Screening> screenings = new java.util.ArrayList<>(items.size());
        List<Map<String, Object>> screened = new java.util.ArrayList<>(items.size());
        for (Map<String, Object> item : items) {
            Map<String, Object> single = screenSingle(item, screenings);
            batchResults.add(single);
            if (!single.containsKey("error")) {
                screened.add(single);
            }
        }
        if (recorder != null && !screenings.isEmpty()) {
            List<java.util.UUID> ids =
                    recorder.recordAll(
                            "BATCH_NAME", java.util.UUID.randomUUID(), caller, screenings);
            if (ids.size() == screened.size()) {
                for (int i = 0; i < ids.size(); i++) {
                    screened.get(i).put("auditId", ids.get(i));
                }
            }
        }
        Optional<Map<String, AlertDecision>> inForce = inForce(caller);
        if (inForce.isPresent() && screened.size() == screenings.size()) {
            for (int i = 0; i < screened.size(); i++) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> maps =
                        (List<Map<String, Object>>) screened.get(i).get("results");
                markDecisions(inForce, screenings.get(i).results(), maps, screened.get(i));
            }
        }

        Map<String, Object> response = new HashMap<>(3);
        response.put("totalRequests", items.size());
        response.put("screenedAt", Instant.now());
        response.put("results", batchResults);

        return new Reply(200, objectMapper.writeValueAsBytes(response));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> screenSingle(Map<String, Object> item, List<Screening> screenings) {
        String name = (String) item.get("name");
        if (name == null || name.isBlank()) {
            return Map.of("query", "", "error", "name is required");
        }

        double threshold = config.defaultThreshold();
        if (item.containsKey("threshold")) {
            threshold = ((Number) item.get("threshold")).doubleValue();
        }

        Optional<EntityType> entityType = Optional.empty();
        if (item.containsKey("entityType") && item.get("entityType") != null) {
            entityType = Optional.of(EntityType.fromString((String) item.get("entityType")));
        }

        Optional<Set<ListSource>> sources = Optional.empty();
        if (item.containsKey("sources") && item.get("sources") != null) {
            List<String> sourceList = (List<String>) item.get("sources");
            sources =
                    Optional.of(
                            sourceList.stream()
                                    .map(ListSource::fromString)
                                    .collect(Collectors.toSet()));
        }

        ScreeningCriteria criteria;
        try {
            criteria = criteria(item);
        } catch (IllegalArgumentException | ClassCastException e) {
            return Map.of("query", name, "error", String.valueOf(e.getMessage()));
        }
        Set<RiskTopic> topics;
        try {
            topics = topics(item);
        } catch (IllegalArgumentException | ClassCastException e) {
            return Map.of("query", name, "error", String.valueOf(e.getMessage()));
        }

        ScreeningRequest request =
                new ScreeningRequest(name, entityType, sources, threshold, criteria, topics);
        long startNanos = System.nanoTime();
        List<MatchResult> results = matchEngine.screen(request, entityIndex);
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;

        int limit = Math.min(results.size(), config.maxResults());
        screenings.add(new Screening(name, item, threshold, results.subList(0, limit), durationMs));
        List<Map<String, Object>> resultMaps = new java.util.ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            resultMaps.add(toMatchMap(results.get(i)));
        }

        Map<String, Object> singleResponse = new HashMap<>(3);
        singleResponse.put("query", name);
        singleResponse.put("totalMatches", resultMaps.size());
        singleResponse.put("results", resultMaps);
        return singleResponse;
    }

    private Map<String, Object> toEntityMap(SanctionedEntity entity) {
        return EntityJson.entity(entity);
    }

    private Map<String, Object> toMatchMap(MatchResult result) {
        SanctionedEntity entity = result.entity();
        Map<String, Object> entityMap = toEntityMap(result.entity());

        Map<String, Object> map = new HashMap<>(4);
        map.put("entity", entityMap);
        map.put("score", result.score());
        map.put("matchedField", result.matchedField());
        map.put("matchAlgorithm", result.matchAlgorithm());
        DeduplicationIndex res = resolution;
        if (res != null && res.isPopulated()) {
            res.canonicalOf(entity.id())
                    .ifPresent(
                            c -> {
                                map.put("resolvedId", c.canonicalId());
                                List<Map<String, Object>> others =
                                        c.sourceEntities().values().stream()
                                                .flatMap(List::stream)
                                                .filter(e -> !e.id().equals(entity.id()))
                                                .sorted(
                                                        java.util.Comparator.comparing(
                                                                        SanctionedEntity
                                                                                ::listSource)
                                                                .thenComparing(
                                                                        SanctionedEntity::id))
                                                .map(
                                                        e ->
                                                                Map.<String, Object>of(
                                                                        "id",
                                                                        e.id(),
                                                                        "listSource",
                                                                        e.listSource().name(),
                                                                        "primaryName",
                                                                        e.primaryName().fullName()))
                                                .toList();
                                if (!others.isEmpty()) {
                                    map.put("otherListings", others);
                                }
                            });
        }
        if (!result.evidence().isEmpty()) {
            map.put("nameScore", result.nameScore());
            map.put("evidence", result.evidence().stream().map(this::toEvidenceMap).toList());
        }
        return map;
    }

    private Map<String, Object> toEvidenceMap(FieldMatch match) {
        Map<String, Object> map = new HashMap<>(4);
        map.put("field", match.field());
        map.put("outcome", match.outcome().name());
        map.put("recordValue", match.recordValue());
        map.put("contribution", match.contribution());
        return map;
    }

    private Reply screenIdentifiers(byte[] requestBody, Caller caller) throws IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);
        List<String> identifiers = strings(body.get("identifiers"));
        if (identifiers.isEmpty()) {
            return Reply.error("identifiers is required");
        }
        Optional<IdentifierType> type;
        Optional<Set<ListSource>> sources;
        Set<RiskTopic> topics;
        try {
            String typeText = text(body, "type");
            type =
                    typeText == null || typeText.isBlank()
                            ? Optional.empty()
                            : Optional.of(IdentifierType.fromString(typeText));
            List<String> sourceList = strings(body.get("sources"));
            sources =
                    sourceList.isEmpty()
                            ? Optional.empty()
                            : Optional.of(
                                    sourceList.stream()
                                            .map(ListSource::fromString)
                                            .collect(Collectors.toSet()));
            topics = topics(body);
        } catch (IllegalArgumentException | ClassCastException e) {
            return Reply.error(String.valueOf(e.getMessage()).replace("\"", "'"));
        }
        long startNanos = System.nanoTime();
        List<MatchResult> results =
                identifierLookup.find(identifiers, type, sources, topics, 1.0, entityIndex);
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        int limit = Math.min(results.size(), config.maxResults());
        List<Map<String, Object>> resultMaps = new java.util.ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            resultMaps.add(toMatchMap(results.get(i)));
        }
        Map<String, Object> response = new HashMap<>(4);
        response.put("query", String.join(", ", identifiers));
        response.put("totalMatches", resultMaps.size());
        response.put("screenedAt", Instant.now());
        response.put("results", resultMaps);
        if (recorder != null) {
            recorder.record(
                            "IDENTIFIER",
                            caller,
                            new Screening(
                                    String.join(", ", identifiers),
                                    body,
                                    1.0,
                                    results.subList(0, limit),
                                    durationMs))
                    .ifPresent(id -> response.put("auditId", id));
        }
        markDecisions(inForce(caller), results, resultMaps, response);
        return new Reply(200, objectMapper.writeValueAsBytes(response));
    }

    private Reply screenWallet(byte[] requestBody, Caller caller) throws IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);
        String address = text(body, "address");
        if (address == null || address.isBlank()) {
            return Reply.error("Address must not be blank");
        }
        Optional<Set<ListSource>> sources;
        try {
            List<String> sourceList = strings(body.get("sources"));
            sources =
                    sourceList.isEmpty()
                            ? Optional.empty()
                            : Optional.of(
                                    sourceList.stream()
                                            .map(ListSource::fromString)
                                            .collect(Collectors.toSet()));
        } catch (IllegalArgumentException | ClassCastException e) {
            return Reply.error(String.valueOf(e.getMessage()).replace("\"", "'"));
        }
        long startNanos = System.nanoTime();
        WalletLookup.Result result =
                WalletLookup.screen(address, entityIndex.all(), sources, entityIndex::findById);
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        Map<String, Object> response = new java.util.LinkedHashMap<>(8);
        response.put("address", result.address());
        response.put("normalizedAddress", result.normalizedAddress());
        response.put("chain", result.chain());
        response.put("listed", result.hit());
        response.put("totalMatches", result.matches().size());
        response.put("screenedAt", Instant.now());
        response.put("matches", result.matches().stream().map(this::toEntityMap).toList());
        response.put("linkedTo", result.holders().stream().map(this::toEntityMap).toList());
        if (recorder != null) {
            recorder.recordResult(
                            "WALLET",
                            caller,
                            address,
                            body,
                            1.0,
                            result.hit() ? "MATCH" : "NO_MATCH",
                            result.matches().size(),
                            result.hit() ? 1.0 : null,
                            Map.of(
                                    "normalizedAddress", String.valueOf(result.normalizedAddress()),
                                    "chain", String.valueOf(result.chain()),
                                    "matches", ids(result.matches()),
                                    "linkedTo", ids(result.holders())),
                            durationMs)
                    .ifPresent(id -> response.put("auditId", id));
        }
        return new Reply(200, objectMapper.writeValueAsBytes(response));
    }

    private static List<String> ids(List<SanctionedEntity> entities) {
        return entities.stream().map(e -> e.listSource().name() + "/" + e.id()).toList();
    }

    /** Reads the optional {@code topics} field: topic names such as SANCTION or codes. */
    private static Set<RiskTopic> topics(Map<String, Object> body) {
        return strings(body.get("topics")).stream()
                .filter(t -> !t.isBlank())
                .map(RiskTopic::fromString)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static List<String> strings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            return list.stream().filter(java.util.Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of(String.valueOf(value));
    }

    /**
     * Reads the facts beyond the name: dateOfBirth, placeOfBirth, country, address, identifiers (a
     * string or an array of strings) and gender.
     */
    private static ScreeningCriteria criteria(Map<String, Object> body) {
        Object ids = body.get("identifiers");
        List<String> identifiers =
                ids == null
                        ? List.of()
                        : ids instanceof List<?> list
                                ? list.stream().map(String::valueOf).toList()
                                : List.of(String.valueOf(ids));
        return ScreeningCriteria.parse(
                text(body, "dateOfBirth"),
                text(body, "placeOfBirth"),
                text(body, "country"),
                text(body, "address"),
                identifiers,
                text(body, "gender"));
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private Map<String, Object> toAddressMap(Address address) {
        Map<String, Object> map = new HashMap<>(6);
        map.put("street", address.street());
        map.put("city", address.city());
        map.put("stateOrProvince", address.stateOrProvince());
        map.put("postalCode", address.postalCode());
        map.put("country", address.country());
        map.put("fullAddress", address.fullAddress());
        return map;
    }

    private void emitAuditEvent(
            String name,
            double threshold,
            List<MatchResult> results,
            Instant screenedAt,
            long durationMs) {
        try {
            int auditLimit = Math.min(results.size(), config.maxResults());
            List<ScreeningAuditEvent.AuditMatchEntry> entries =
                    results.stream()
                            .limit(auditLimit)
                            .map(ScreeningAuditEvent.AuditMatchEntry::from)
                            .toList();

            List<String> algorithms =
                    results.stream().map(MatchResult::matchAlgorithm).distinct().toList();

            ScreeningAuditEvent.Outcome outcome =
                    results.isEmpty()
                            ? ScreeningAuditEvent.Outcome.NO_MATCH
                            : ScreeningAuditEvent.Outcome.MATCH;

            auditEmitter.emit(
                    new ScreeningAuditEvent(
                            UUID.randomUUID().toString(),
                            name,
                            threshold,
                            results.size(),
                            entries,
                            outcome,
                            screenedAt,
                            durationMs,
                            algorithms,
                            null));
        } catch (Exception e) {
            log.warn("Failed to emit audit event for query [name={}]", name, e);
        }
    }
}
