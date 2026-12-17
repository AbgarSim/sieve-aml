package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.decision.AlertDecisions;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/decisions on the Vert.x server (roadmap 4.4): confirm or clear a hit of a stored
 * screening, and approve or reject a decision as the second reviewer. Same paths, fields and bearer
 * token as the Spring server; needs a database.
 */
public final class DecisionHandler {

    private static final Logger log = LoggerFactory.getLogger(DecisionHandler.class);
    private static final int MAX_PAGE = 500;

    private final Optional<AlertDecisions> decisions;
    private final Optional<AlertDecisionStore> store;
    private final StoreAccess access;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param decisions takes and reviews decisions, empty when no database is configured
     * @param store lists them, empty when no database is configured
     * @param token the bearer token callers must send; blank keeps the endpoints closed
     * @param objectMapper reads requests and writes responses
     */
    public DecisionHandler(
            Optional<AlertDecisions> decisions,
            Optional<AlertDecisionStore> store,
            String token,
            ObjectMapper objectMapper) {
        this.decisions = decisions;
        this.store = store;
        this.access =
                new StoreAccess(
                        decisions.isPresent() && store.isPresent(),
                        token,
                        "Decisions need a database: set SIEVE_DATABASE_URL");
        this.objectMapper = objectMapper;
    }

    /** POST /api/v1/decisions: confirms a hit as the customer or clears it as a false positive. */
    public void handleDecide(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        Map<String, Object> body;
        UUID auditId;
        String list;
        String entityId;
        try {
            body = body(ctx);
            auditId = UUID.fromString(required(body, "auditId"));
            list = required(body, "list");
            entityId = required(body, "entityId");
            required(body, "decision");
            required(body, "note");
        } catch (IllegalArgumentException e) {
            StoreAccess.error(ctx.response(), 400, String.valueOf(e.getMessage()));
            return;
        }
        String actor = ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER);
        run(
                ctx,
                201,
                () ->
                        decisions
                                .orElseThrow()
                                .decide(
                                        auditId,
                                        list,
                                        entityId,
                                        String.valueOf(body.get("decision")),
                                        String.valueOf(body.get("note")),
                                        actor));
    }

    /** GET /api/v1/decisions/:id: one decision and its review. */
    public void handleGet(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(ctx.pathParam("id"));
        } catch (IllegalArgumentException e) {
            StoreAccess.error(ctx.response(), 400, "id must be a UUID");
            return;
        }
        run(
                ctx,
                200,
                () ->
                        store.orElseThrow()
                                .find(id)
                                .orElseThrow(
                                        () ->
                                                new StoreRequestException(
                                                        StoreRequestException.NOT_FOUND,
                                                        "No decision " + id)));
    }

    /**
     * GET /api/v1/decisions: decisions newest first, filtered by {@code reference} and {@code
     * pending}, paged with {@code before} and {@code limit} (at most 500).
     */
    public void handleList(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String reference;
        boolean pending;
        Instant before;
        int limit;
        try {
            reference = blankToNull(ctx.request().getParam("reference"));
            pending = Boolean.parseBoolean(ctx.request().getParam("pending"));
            String b = blankToNull(ctx.request().getParam("before"));
            before = b == null ? null : Instant.parse(b);
            String l = blankToNull(ctx.request().getParam("limit"));
            limit = Math.max(1, Math.min(MAX_PAGE, l == null ? 100 : Integer.parseInt(l)));
        } catch (NumberFormatException | DateTimeParseException e) {
            StoreAccess.error(ctx.response(), 400, "Invalid parameter: " + e.getMessage());
            return;
        }
        run(
                ctx,
                200,
                () -> {
                    List<AlertDecision> page =
                            store.orElseThrow().list(reference, pending, before, limit);
                    Map<String, Object> response = new LinkedHashMap<>();
                    response.put("decisions", page);
                    response.put(
                            "next",
                            page.size() < limit ? null : page.get(page.size() - 1).decidedAt());
                    return response;
                });
    }

    /** POST /api/v1/decisions/:id/review: approves or rejects a decision as the second reviewer. */
    public void handleReview(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        UUID id;
        boolean approved;
        Object note;
        try {
            id = UUID.fromString(ctx.pathParam("id"));
            Map<String, Object> body = body(ctx);
            if (!(body.get("approved") instanceof Boolean b)) {
                throw new IllegalArgumentException("approved must be true or false");
            }
            approved = b;
            note = body.get("note");
        } catch (IllegalArgumentException e) {
            StoreAccess.error(ctx.response(), 400, String.valueOf(e.getMessage()));
            return;
        }
        String actor = ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER);
        run(
                ctx,
                200,
                () ->
                        decisions
                                .orElseThrow()
                                .review(
                                        id,
                                        approved,
                                        note == null ? null : String.valueOf(note),
                                        actor));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body(RoutingContext ctx) {
        Buffer buffer = ctx.body() == null ? null : ctx.body().buffer();
        if (buffer == null || buffer.length() == 0) {
            throw new IllegalArgumentException("A JSON body is required");
        }
        try {
            Object value = objectMapper.readValue(buffer.getBytes(), Object.class);
            if (value instanceof Map<?, ?> map) {
                return (Map<String, Object>) map;
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("The body is not valid JSON");
        }
        throw new IllegalArgumentException("The body must be a JSON object");
    }

    private static String required(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return String.valueOf(value).strip();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private interface Work {
        Object run() throws Exception;
    }

    private void run(RoutingContext ctx, int status, Work work) {
        ctx.vertx()
                .executeBlocking(() -> objectMapper.writeValueAsBytes(work.run()), false)
                .onSuccess(
                        bytes ->
                                ctx.response()
                                        .setStatusCode(status)
                                        .putHeader("content-type", "application/json")
                                        .putHeader("content-length", String.valueOf(bytes.length))
                                        .end(Buffer.buffer(bytes)))
                .onFailure(
                        e -> {
                            if (e instanceof StoreRequestException refused) {
                                StoreAccess.error(
                                        ctx.response(), refused.status(), refused.getMessage());
                            } else {
                                log.error("Decision request failed", e);
                                StoreAccess.error(
                                        ctx.response(), 500, String.valueOf(e.getMessage()));
                            }
                        });
    }
}
