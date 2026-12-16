package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.ingest.dataset.DatasetApi;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles GET /api/v1/datasets, /datasets/:number, /changes and /alerts with the same logic as the
 * Spring server ({@link DatasetApi}).
 */
public final class DatasetHandler {

    private static final Logger log = LoggerFactory.getLogger(DatasetHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";

    private final DatasetApi api;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param api the shared endpoint logic
     * @param objectMapper writes the responses
     */
    public DatasetHandler(DatasetApi api, ObjectMapper objectMapper) {
        this.api = api;
        this.objectMapper = objectMapper;
    }

    /** GET /api/v1/datasets: every dataset version, newest first. */
    public void handleDatasets(RoutingContext ctx) {
        write(ctx, 200, api.datasets());
    }

    /** GET /api/v1/datasets/:number: one version with its changed record ids, or 404. */
    public void handleDataset(RoutingContext ctx) {
        long number;
        try {
            number = Long.parseLong(ctx.pathParam("number"));
        } catch (NumberFormatException e) {
            writeError(ctx, 400, "number must be a whole number");
            return;
        }
        api.dataset(number)
                .ifPresentOrElse(
                        version -> write(ctx, 200, version),
                        () -> writeError(ctx, 404, "Unknown dataset version " + number));
    }

    /** GET /api/v1/changes?since=N&limit=M: record changes after version N, oldest first. */
    public void handleChanges(RoutingContext ctx) {
        try {
            long since = parse(ctx.queryParams().get("since"), 0);
            long limit = parse(ctx.queryParams().get("limit"), 10_000);
            write(ctx, 200, api.changes(since, (int) Math.min(limit, Integer.MAX_VALUE)));
        } catch (NumberFormatException e) {
            writeError(ctx, 400, "since and limit must be whole numbers");
        }
    }

    /** GET /api/v1/alerts: recent failed fetches and sharp drops. */
    public void handleAlerts(RoutingContext ctx) {
        write(ctx, 200, api.alerts());
    }

    private static long parse(String value, long fallback) {
        return value == null || value.isBlank() ? fallback : Long.parseLong(value.strip());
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
            log.error("Dataset response failed", e);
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
