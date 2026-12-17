package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.audit.AuditPageDto;
import dev.sieve.store.audit.AuditRecord;
import dev.sieve.store.audit.AuditRecordDto;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.audit.AuditTrail.AuditFilter;
import dev.sieve.store.audit.ScreeningReplayer;
import io.vertx.core.MultiMap;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/audit on the Vert.x server: the stored screenings, an export and a chain check,
 * with the Spring server's paths, parameters, fields and bearer-token rule ({@code
 * SIEVE_AUDIT_TOKEN}; while it is empty every request is refused with 403).
 */
public final class AuditHandler {

    private static final Logger log = LoggerFactory.getLogger(AuditHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";
    private static final int MAX_PAGE = 500;

    private final Optional<AuditTrail> trail;
    private final StoreAccess access;
    private final ObjectMapper objectMapper;
    private ScreeningReplayer replayer;

    /**
     * Creates the handler.
     *
     * @param trail the audit trail, empty when no database is configured
     * @param token the bearer token readers must send; blank keeps the endpoints closed
     * @param objectMapper writes the responses
     */
    public AuditHandler(Optional<AuditTrail> trail, String token, ObjectMapper objectMapper) {
        this.trail = trail;
        this.access =
                new StoreAccess(
                        trail.isPresent(),
                        token,
                        "The audit trail needs a database: set SIEVE_DATABASE_URL");
        this.objectMapper = objectMapper;
    }

    /** GET /api/v1/audit: stored screenings, newest first, filtered and paged. */
    public void handleList(RoutingContext ctx) {
        if (!allowed(ctx)) {
            return;
        }
        MultiMap params = ctx.queryParams();
        blocking(
                ctx,
                () -> {
                    int size = Math.max(1, Math.min(intParam(params, "limit", 50), MAX_PAGE));
                    String before = params.get("before");
                    List<AuditRecord> records =
                            trail.orElseThrow()
                                    .list(
                                            filter(params),
                                            before == null || before.isBlank()
                                                    ? null
                                                    : Long.parseLong(before.strip()),
                                            size);
                    Long next =
                            records.size() == size ? records.get(records.size() - 1).seq() : null;
                    return objectMapper.writeValueAsBytes(
                            new AuditPageDto(
                                    records.stream().map(AuditRecordDto::from).toList(), next));
                });
    }

    /** GET /api/v1/audit/:id: one stored screening, or 404. */
    public void handleGet(RoutingContext ctx) {
        if (!allowed(ctx)) {
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(ctx.pathParam("id"));
        } catch (IllegalArgumentException e) {
            writeError(ctx.response(), 400, "id must be a UUID");
            return;
        }
        ctx.vertx()
                .executeBlocking(() -> trail.orElseThrow().find(id), false)
                .onSuccess(
                        found ->
                                found.ifPresentOrElse(
                                        rec -> write(ctx, AuditRecordDto.from(rec)),
                                        () ->
                                                writeError(
                                                        ctx.response(),
                                                        404,
                                                        "No audit record " + id)))
                .onFailure(e -> fail(ctx, e));
    }

    /**
     * Re-runs stored screenings on {@code POST /api/v1/audit/:id/replay}.
     *
     * @param replayer the replayer, or {@code null} to answer 404
     * @return this handler
     */
    public AuditHandler withReplay(ScreeningReplayer replayer) {
        this.replayer = replayer;
        return this;
    }

    /**
     * POST /api/v1/audit/:id/replay: re-runs a stored screening against the records of the dataset
     * version it used and compares the results, or 404.
     */
    public void handleReplay(RoutingContext ctx) {
        if (!allowed(ctx)) {
            return;
        }
        if (replayer == null) {
            writeError(ctx.response(), 404, "Re-runs need a database: set SIEVE_DATABASE_URL");
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(ctx.pathParam("id"));
        } catch (IllegalArgumentException e) {
            writeError(ctx.response(), 400, "id must be a UUID");
            return;
        }
        ctx.vertx()
                .executeBlocking(() -> trail.orElseThrow().find(id).map(replayer::replay), false)
                .onSuccess(
                        found ->
                                found.ifPresentOrElse(
                                        replay -> write(ctx, replay),
                                        () ->
                                                writeError(
                                                        ctx.response(),
                                                        404,
                                                        "No audit record " + id)))
                .onFailure(e -> fail(ctx, e));
    }

    /** GET /api/v1/audit/export: matching records as JSON lines, oldest first. */
    public void handleExport(RoutingContext ctx) {
        if (!allowed(ctx)) {
            return;
        }
        AuditFilter filter;
        try {
            filter = filter(ctx.queryParams());
        } catch (DateTimeParseException e) {
            writeError(ctx.response(), 400, "from and to must be ISO-8601 times");
            return;
        }
        blocking(
                ctx,
                () -> {
                    StringBuilder lines = new StringBuilder();
                    trail.orElseThrow()
                            .export(
                                    filter,
                                    rec -> {
                                        try {
                                            lines.append(
                                                            objectMapper.writeValueAsString(
                                                                    AuditRecordDto.from(rec)))
                                                    .append('\n');
                                        } catch (Exception e) {
                                            throw new IllegalStateException(e);
                                        }
                                    });
                    return lines.toString().getBytes(StandardCharsets.UTF_8);
                },
                "application/x-ndjson",
                "attachment; filename=\"sieve-audit.jsonl\"");
    }

    /** GET /api/v1/audit/verify: recomputes every hash and link of the chain. */
    public void handleVerify(RoutingContext ctx) {
        if (!allowed(ctx)) {
            return;
        }
        blocking(ctx, () -> objectMapper.writeValueAsBytes(trail.orElseThrow().verify()));
    }

    private boolean allowed(RoutingContext ctx) {
        return access.allowed(ctx);
    }

    static AuditFilter filter(MultiMap params) {
        String outcome = blankToNull(params.get("outcome"));
        return new AuditFilter(
                instant(params.get("from")),
                instant(params.get("to")),
                blankToNull(params.get("q")),
                outcome == null ? null : outcome.toUpperCase(Locale.ROOT),
                blankToNull(params.get("actor")),
                blankToNull(params.get("reference")));
    }

    private static Instant instant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value.strip());
    }

    private static int intParam(MultiMap params, String name, int fallback) {
        String value = params.get(name);
        return value == null || value.isBlank() ? fallback : Integer.parseInt(value.strip());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private interface Work {
        byte[] run() throws Exception;
    }

    private void blocking(RoutingContext ctx, Work work) {
        blocking(ctx, work, CONTENT_TYPE_JSON, null);
    }

    private void blocking(RoutingContext ctx, Work work, String contentType, String disposition) {
        ctx.vertx()
                .executeBlocking(work::run, false)
                .onSuccess(
                        bytes -> {
                            HttpServerResponse response =
                                    ctx.response()
                                            .setStatusCode(200)
                                            .putHeader("content-type", contentType)
                                            .putHeader(
                                                    "content-length", String.valueOf(bytes.length));
                            if (disposition != null) {
                                response.putHeader("content-disposition", disposition);
                            }
                            response.end(Buffer.buffer(bytes));
                        })
                .onFailure(e -> fail(ctx, e));
    }

    private void write(RoutingContext ctx, Object body) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(body);
            ctx.response()
                    .setStatusCode(200)
                    .putHeader("content-type", CONTENT_TYPE_JSON)
                    .putHeader("content-length", String.valueOf(json.length))
                    .end(Buffer.buffer(json));
        } catch (Exception e) {
            fail(ctx, e);
        }
    }

    private static void fail(RoutingContext ctx, Throwable e) {
        if (e instanceof NumberFormatException || e instanceof DateTimeParseException) {
            writeError(ctx.response(), 400, "Invalid parameter: " + e.getMessage());
        } else {
            log.error("Audit request failed", e);
            writeError(ctx.response(), 500, String.valueOf(e.getMessage()));
        }
    }

    private static void writeError(HttpServerResponse response, int status, String message) {
        StoreAccess.error(response, status, message);
    }
}
