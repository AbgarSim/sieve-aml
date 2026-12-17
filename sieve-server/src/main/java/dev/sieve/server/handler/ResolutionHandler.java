package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.dedup.CanonicalEntity;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.resolution.ResolutionDecision;
import dev.sieve.match.resolution.EntityResolutionService;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/resolution: one party across lists, and reviewers' merge and split decisions,
 * with the same requests and response fields as the Spring server.
 */
public final class ResolutionHandler {

    private static final Logger log = LoggerFactory.getLogger(ResolutionHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";
    private static final String ACTOR_HEADER = "X-Sieve-Actor";

    private final Optional<EntityResolutionService> service;
    private final EntityIndex entityIndex;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param service the running resolution, empty when resolution is switched off
     * @param entityIndex the loaded records
     * @param objectMapper reads requests and writes responses
     */
    public ResolutionHandler(
            Optional<EntityResolutionService> service,
            EntityIndex entityIndex,
            ObjectMapper objectMapper) {
        this.service = service;
        this.entityIndex = entityIndex;
        this.objectMapper = objectMapper;
    }

    /** GET /api/v1/resolution/entities/:id: every record grouped with this one. */
    public void handleEntity(RoutingContext ctx) {
        if (off(ctx)) {
            return;
        }
        String id = ctx.pathParam("id");
        SanctionedEntity record = entityIndex.findById(id).orElse(null);
        if (record == null) {
            writeError(ctx, 404, "No record with id " + id);
            return;
        }
        EntityResolutionService resolution = service.orElseThrow();
        CanonicalEntity canonical = resolution.resolution().canonicalOf(id).orElse(null);
        List<SanctionedEntity> records =
                canonical == null
                        ? List.of(record)
                        : canonical.sourceEntities().values().stream()
                                .flatMap(List::stream)
                                .sorted(
                                        Comparator.comparing(SanctionedEntity::listSource)
                                                .thenComparing(SanctionedEntity::id))
                                .toList();
        Set<String> ids = records.stream().map(SanctionedEntity::id).collect(Collectors.toSet());
        List<ResolutionDecision> decisions =
                resolution.decisions().stream()
                        .filter(d -> ids.contains(d.entityId()) || ids.contains(d.otherEntityId()))
                        .toList();
        Map<String, Object> body = new LinkedHashMap<>(3);
        body.put("resolvedId", canonical == null ? "entity-" + id : canonical.canonicalId());
        body.put("records", records.stream().map(EntityJson::entity).toList());
        body.put("decisions", decisions);
        write(ctx, 200, body);
    }

    /** GET /api/v1/resolution/decisions: every merge and split decision. */
    public void handleDecisions(RoutingContext ctx) {
        if (!off(ctx)) {
            write(ctx, 200, service.orElseThrow().decisions());
        }
    }

    /** POST /api/v1/resolution/decisions: records a MERGE or SPLIT decision, 201 on success. */
    @SuppressWarnings("unchecked")
    public void handleDecide(RoutingContext ctx) {
        if (off(ctx)) {
            return;
        }
        try {
            Map<String, Object> body =
                    objectMapper.readValue(ctx.body().buffer().getBytes(), Map.class);
            String kind = text(body, "kind");
            String entityId = text(body, "entityId");
            String otherEntityId = text(body, "otherEntityId");
            if (kind == null || entityId == null || otherEntityId == null) {
                writeError(ctx, 400, "kind, entityId and otherEntityId are required");
                return;
            }
            String by = text(body, "decidedBy");
            if (by == null) {
                by = ctx.request().getHeader(ACTOR_HEADER);
            }
            ResolutionDecision decision =
                    service.orElseThrow()
                            .decide(
                                    ResolutionDecision.Kind.valueOf(kind.toUpperCase(Locale.ROOT)),
                                    entityId,
                                    otherEntityId,
                                    by,
                                    text(body, "note"));
            write(ctx, 201, decision);
        } catch (IllegalArgumentException | ClassCastException e) {
            writeError(ctx, 400, String.valueOf(e.getMessage()));
        } catch (Exception e) {
            log.error("Resolution decision failed", e);
            writeError(ctx, 500, String.valueOf(e.getMessage()));
        }
    }

    /** DELETE /api/v1/resolution/decisions/:id: withdraws a decision, 204 or 404. */
    public void handleWithdraw(RoutingContext ctx) {
        if (off(ctx)) {
            return;
        }
        if (service.orElseThrow().withdraw(ctx.pathParam("id")).isPresent()) {
            ctx.response().setStatusCode(204).end();
        } else {
            writeError(ctx, 404, "No decision with id " + ctx.pathParam("id"));
        }
    }

    private boolean off(RoutingContext ctx) {
        if (service.isEmpty()) {
            writeError(ctx, 404, "Entity resolution is off (SIEVE_RESOLUTION_ENABLED=false)");
            return true;
        }
        return false;
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null || String.valueOf(value).isBlank()
                ? null
                : String.valueOf(value).strip();
    }

    private void write(RoutingContext ctx, int status, Object body) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(body);
            ctx.response()
                    .setStatusCode(status)
                    .putHeader("content-type", CONTENT_TYPE_JSON)
                    .putHeader("content-length", String.valueOf(json.length))
                    .end(Buffer.buffer(json));
        } catch (Exception e) {
            log.error("Resolution response failed", e);
            writeError(ctx, 500, String.valueOf(e.getMessage()));
        }
    }

    private static void writeError(RoutingContext ctx, int status, String message) {
        ctx.response()
                .setStatusCode(status)
                .putHeader("content-type", CONTENT_TYPE_JSON)
                .end("{\"error\":\"" + message.replace("\"", "'") + "\"}");
    }
}
