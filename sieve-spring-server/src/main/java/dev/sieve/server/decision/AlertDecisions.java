package dev.sieve.server.decision;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.dataset.EntityDigest;
import dev.sieve.server.audit.AuditEntry;
import dev.sieve.server.audit.AuditTrail;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.audit.ScreeningAuditRecorder.Caller;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.HitDecisionDto;
import dev.sieve.server.dto.MatchResultDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Alert handling (roadmap 4.4): analysts confirm a hit as the customer or clear it as a false
 * positive, optionally subject to a second reviewer. A clearance in force works as an allow list
 * entry: the same customer's later screenings mark the hit as cleared and leave it out of {@code
 * openMatches}, and monitoring does not send it to the webhook, until the list changes the record.
 */
public class AlertDecisions {

    private static final Logger log = LoggerFactory.getLogger(AlertDecisions.class);
    private static final Set<String> DECIDABLE =
            Set.of("NAME", "BATCH_NAME", "IDENTIFIER", "MONITORING");
    private static final TypeReference<List<Map<String, Object>>> HITS = new TypeReference<>() {};

    private final AlertDecisionStore store;
    private final AuditTrail trail;
    private final ScreeningAuditRecorder recorder;
    private final EntityIndex index;
    private final SieveProperties properties;
    private final ObjectMapper objectMapper;

    /**
     * Creates the service.
     *
     * @param store where decisions are kept
     * @param trail the screenings decisions are taken on
     * @param recorder stores each decision and review in the audit trail
     * @param index the loaded records, for the digest of a decided record
     * @param properties the second-review setting
     * @param objectMapper reads stored screening results
     */
    public AlertDecisions(
            AlertDecisionStore store,
            AuditTrail trail,
            ScreeningAuditRecorder recorder,
            EntityIndex index,
            SieveProperties properties,
            ObjectMapper objectMapper) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.trail = Objects.requireNonNull(trail, "trail must not be null");
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.index = Objects.requireNonNull(index, "index must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * Takes a decision on one hit of a stored screening.
     *
     * @param screeningId the audit record of the screening
     * @param list the hit record's list
     * @param entityId the hit record's id
     * @param decision {@code CONFIRMED} or {@code CLEARED}
     * @param note why; required
     * @param actor who decides; required
     * @return the stored decision
     */
    public AlertDecision decide(
            UUID screeningId,
            String list,
            String entityId,
            String decision,
            String note,
            String actor) {
        String who = required(actor, "X-Sieve-Actor header naming who decides");
        String why = required(note, "note");
        String what = required(decision, "decision").toUpperCase(Locale.ROOT);
        if (!what.equals(AlertDecision.CONFIRMED) && !what.equals(AlertDecision.CLEARED)) {
            throw bad("decision must be CONFIRMED or CLEARED");
        }
        AuditEntry screening =
                trail.find(screeningId)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "No screening "
                                                        + screeningId
                                                        + " in the audit trail"))
                        .entry();
        if (!DECIDABLE.contains(screening.kind())) {
            throw bad("Decisions on " + screening.kind() + " screenings are not supported");
        }
        if (screening.reference() == null || screening.reference().isBlank()) {
            throw bad(
                    "The screening has no customer reference; screen with an X-Sieve-Reference"
                            + " header so the decision can apply to that customer");
        }
        Map<String, Object> hit = hitOf(screening, list, entityId);
        SanctionedEntity record =
                index.findById(entityId)
                        .filter(e -> e.listSource().name().equals(list))
                        .orElse(null);
        String digest = record == null ? null : digest(record);
        boolean needsReview = properties.decisions().needsReview(what);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("screeningId", screeningId.toString());
        request.put("list", list);
        request.put("entityId", entityId);
        request.put("decision", what);
        request.put("note", why);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("decisionId", id.toString());
        result.put("needsReview", needsReview);
        result.put("recordDigest", digest);
        UUID auditId =
                recorder.recordResult(
                                "DECISION",
                                new Caller(who, screening.reference()),
                                list + "/" + entityId,
                                request,
                                0.0,
                                what,
                                1,
                                hit.get("score") instanceof Number n ? n.doubleValue() : null,
                                result,
                                0)
                        .orElse(null);
        AlertDecision d =
                new AlertDecision(
                        id,
                        now,
                        screening.reference(),
                        list,
                        entityId,
                        record != null ? record.primaryName().fullName() : (String) hit.get("name"),
                        digest,
                        what,
                        why,
                        who,
                        screeningId,
                        needsReview,
                        auditId,
                        null);
        store.insert(d);
        log.info(
                "Hit decision [id={}, reference={}, hit={}, decision={}, by={}, needsReview={}]",
                id,
                d.reference(),
                d.key(),
                what,
                who,
                needsReview);
        return d;
    }

    /**
     * Approves or rejects a decision waiting for a second reviewer.
     *
     * @param decisionId the decision
     * @param approved whether it is approved
     * @param note the reviewer's note, may be {@code null}
     * @param actor who reviews; required and not the person who decided
     * @return the decision with its review
     */
    public AlertDecision review(UUID decisionId, boolean approved, String note, String actor) {
        String who = required(actor, "X-Sieve-Actor header naming who reviews");
        AlertDecision d =
                store.find(decisionId)
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "No decision " + decisionId));
        if (!d.needsReview()) {
            throw conflict("This decision needs no review");
        }
        if (d.review() != null) {
            throw conflict("This decision was already reviewed");
        }
        if (d.decidedBy().equalsIgnoreCase(who)) {
            throw conflict("The second reviewer must be someone other than " + d.decidedBy());
        }
        UUID reviewId = UUID.randomUUID();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("decisionId", decisionId.toString());
        request.put("approved", approved);
        request.put("note", note);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", reviewId.toString());
        result.put("decision", d.decision());
        result.put("decidedBy", d.decidedBy());
        UUID auditId =
                recorder.recordResult(
                                "DECISION_REVIEW",
                                new Caller(who, d.reference()),
                                d.key(),
                                request,
                                0.0,
                                approved ? "APPROVED" : "REJECTED",
                                1,
                                null,
                                result,
                                0)
                        .orElse(null);
        DecisionReview review =
                new DecisionReview(
                        reviewId,
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        who,
                        approved,
                        note == null || note.isBlank() ? null : note.strip(),
                        auditId);
        if (!store.insertReview(decisionId, review)) {
            throw conflict("This decision was already reviewed");
        }
        log.info("Hit decision reviewed [id={}, approved={}, by={}]", decisionId, approved, who);
        return store.find(decisionId).orElseThrow();
    }

    /**
     * Marks a screening response's results with the decisions in force for the customer, and counts
     * the results that still alert. Without a reference, or when the decisions cannot be read, the
     * response is returned unchanged.
     *
     * @param reference the customer, from {@code X-Sieve-Reference}, may be {@code null}
     * @param results the results behind the response, in the same order
     * @param response the response
     * @return the marked response
     */
    public ScreeningResponseDto mark(
            String reference, List<MatchResult> results, ScreeningResponseDto response) {
        if (reference == null || reference.isBlank()) {
            return response;
        }
        Map<String, AlertDecision> decisions;
        try {
            decisions = store.inForce(reference.strip());
        } catch (RuntimeException e) {
            log.warn("Reading hit decisions failed [reference={}]", reference, e);
            return response;
        }
        List<MatchResultDto> marked = new ArrayList<>(response.results().size());
        int open = 0;
        for (int i = 0; i < response.results().size(); i++) {
            MatchResultDto dto = response.results().get(i);
            SanctionedEntity e = i < results.size() ? results.get(i).entity() : null;
            AlertDecision d =
                    e == null ? null : decisions.get(e.listSource().name() + "/" + e.id());
            if (d == null) {
                marked.add(dto);
                open++;
                continue;
            }
            String digest = digest(e);
            marked.add(
                    dto.withDecision(
                            new HitDecisionDto(
                                    d.id(),
                                    d.decision(),
                                    d.decidedBy(),
                                    d.decidedAt(),
                                    d.note(),
                                    !Objects.equals(d.recordDigest(), digest))));
            if (!d.clears(digest)) {
                open++;
            }
        }
        return response.withDecisions(marked, open);
    }

    /**
     * The decisions in force for a customer, by {@code LIST/id}; empty when they cannot be read.
     *
     * @param reference the customer
     * @return the decisions
     */
    public Map<String, AlertDecision> inForce(String reference) {
        try {
            return store.inForce(reference);
        } catch (RuntimeException e) {
            log.warn("Reading hit decisions failed [reference={}]", reference, e);
            return Map.of();
        }
    }

    /**
     * The digest a decision keeps for a record.
     *
     * @param e the record
     * @return 16 hex digits
     */
    public static String digest(SanctionedEntity e) {
        return String.format("%016x", EntityDigest.of(e));
    }

    private Map<String, Object> hitOf(AuditEntry screening, String list, String entityId) {
        List<Map<String, Object>> hits;
        try {
            hits = objectMapper.readValue(screening.result(), HITS);
        } catch (IOException e) {
            throw new IllegalStateException("Stored screening result cannot be read", e);
        }
        return hits.stream()
                .filter(
                        h ->
                                Objects.equals(String.valueOf(h.get("entityId")), entityId)
                                        && Objects.equals(String.valueOf(h.get("list")), list))
                .findFirst()
                .orElseThrow(() -> bad(list + "/" + entityId + " is not a hit of that screening"));
    }

    private static String required(String value, String what) {
        if (value == null || value.isBlank()) {
            throw bad(what + " is required");
        }
        return value.strip();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
