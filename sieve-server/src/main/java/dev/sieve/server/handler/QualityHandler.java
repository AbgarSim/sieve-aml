package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.ingest.dataset.QualityReport;
import dev.sieve.store.quality.QualityStore;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles the data quality endpoints on the Vert.x server (roadmap 4.5): {@code /api/v1/quality}
 * and {@code /api/v1/datasets/:number/quality}, with the Spring server's fields. Reports are kept
 * in the database, so without one both answer 404.
 */
public final class QualityHandler {

    private static final Logger log = LoggerFactory.getLogger(QualityHandler.class);

    private final Optional<QualityStore> store;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param store the quality reports, empty when no database is configured
     * @param objectMapper writes the responses
     */
    public QualityHandler(Optional<QualityStore> store, ObjectMapper objectMapper) {
        this.store = store;
        this.objectMapper = objectMapper;
    }

    /** GET /api/v1/quality: each list's latest report, and whether all pass. */
    public void handleLatest(RoutingContext ctx) {
        if (missing(ctx)) {
            return;
        }
        run(
                ctx,
                () -> {
                    List<QualityReport> latest = store.orElseThrow().latest();
                    List<String> failing =
                            latest.stream()
                                    .filter(r -> !r.passed())
                                    .map(r -> r.source().name())
                                    .toList();
                    Map<String, Object> summary = new LinkedHashMap<>();
                    summary.put("passed", failing.isEmpty());
                    summary.put("failing", failing);
                    summary.put("lists", latest);
                    return summary;
                });
    }

    /** GET /api/v1/datasets/:number/quality: the reports of one dataset version. */
    public void handleVersion(RoutingContext ctx) {
        if (missing(ctx)) {
            return;
        }
        long number;
        try {
            number = Long.parseLong(ctx.pathParam("number"));
        } catch (NumberFormatException e) {
            StoreAccess.error(ctx.response(), 400, "number must be a whole number");
            return;
        }
        run(ctx, () -> store.orElseThrow().forVersion(number));
    }

    private boolean missing(RoutingContext ctx) {
        if (store.isEmpty()) {
            StoreAccess.error(
                    ctx.response(), 404, "Quality reports need a database: set SIEVE_DATABASE_URL");
            return true;
        }
        return false;
    }

    private void run(RoutingContext ctx, Callable<Object> work) {
        ctx.vertx()
                .executeBlocking(() -> objectMapper.writeValueAsBytes(work.call()), false)
                .onSuccess(
                        bytes ->
                                ctx.response()
                                        .setStatusCode(200)
                                        .putHeader("content-type", "application/json")
                                        .putHeader("content-length", String.valueOf(bytes.length))
                                        .end(Buffer.buffer(bytes)))
                .onFailure(
                        e -> {
                            log.error("Quality request failed", e);
                            StoreAccess.error(ctx.response(), 500, String.valueOf(e.getMessage()));
                        });
    }
}
