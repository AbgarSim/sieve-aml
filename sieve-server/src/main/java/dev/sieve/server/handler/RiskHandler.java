package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.risk.RiskApi;
import dev.sieve.server.ServerConfig;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles POST /api/v1/risk/assess: scores the behaviour of each subject in a batch of
 * transactions, screening every counterparty against the loaded lists.
 */
public final class RiskHandler {

    private static final Logger log = LoggerFactory.getLogger(RiskHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";

    private final MatchEngine matchEngine;
    private final EntityIndex entityIndex;
    private final ObjectMapper objectMapper;
    private final ServerConfig config;

    public RiskHandler(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            ObjectMapper objectMapper,
            ServerConfig config) {
        this.matchEngine = matchEngine;
        this.entityIndex = entityIndex;
        this.objectMapper = objectMapper;
        this.config = config;
    }

    /** Assesses the request's transactions on a worker thread, off the event loop. */
    public void handle(RoutingContext ctx) {
        byte[] requestBody = ctx.body().buffer().getBytes();
        ctx.vertx()
                .executeBlocking(() -> assess(requestBody), false)
                .onSuccess(json -> writeJson(ctx, 200, json))
                .onFailure(
                        e -> {
                            if (e instanceof IllegalArgumentException
                                    || e instanceof ClassCastException
                                    || e instanceof NullPointerException
                                    || e instanceof IOException) {
                                writeError(ctx, 400, String.valueOf(e.getMessage()));
                            } else {
                                log.error("Risk assessment failed", e);
                                writeError(ctx, 500, String.valueOf(e.getMessage()));
                            }
                        });
    }

    private byte[] assess(byte[] requestBody) throws IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);
        return objectMapper.writeValueAsBytes(
                new RiskApi(matchEngine, entityIndex, config.defaultThreshold()).assess(body));
    }

    private static void writeJson(RoutingContext ctx, int statusCode, byte[] json) {
        ctx.response()
                .setStatusCode(statusCode)
                .putHeader("content-type", CONTENT_TYPE_JSON)
                .putHeader("content-length", String.valueOf(json.length))
                .end(Buffer.buffer(json));
    }

    private static void writeError(RoutingContext ctx, int statusCode, String message) {
        ctx.response()
                .setStatusCode(statusCode)
                .putHeader("content-type", CONTENT_TYPE_JSON)
                .end("{\"error\":\"" + message.replace("\"", "'") + "\"}");
    }
}
