package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.media.AdverseMediaQuery;
import dev.sieve.core.media.AdverseMediaReport;
import dev.sieve.core.media.AdverseMediaSearch;
import dev.sieve.core.media.MediaArticle;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles POST /api/v1/adverse-media (experimental): candidate news articles about a name, with the
 * Spring server's request and response fields. Off unless {@code SIEVE_ADVERSE_MEDIA_ENABLED=true};
 * while off it answers 503.
 */
public final class AdverseMediaHandler {

    /** How the result may be used, the same text the Spring server returns. */
    public static final String NOTICE =
            "Experimental. Candidate articles that mention the name, not a match: they may be about"
                    + " someone else and must be read and confirmed by an analyst. An empty list"
                    + " does not clear the name.";

    private static final Logger log = LoggerFactory.getLogger(AdverseMediaHandler.class);
    private static final String CONTENT_TYPE_JSON = "application/json";

    private final Optional<AdverseMediaSearch> search;
    private final int lookbackDays;
    private final int maxArticles;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param search the news index, empty when adverse media is off
     * @param lookbackDays days searched when the request gives none
     * @param maxArticles articles returned when the request gives no limit
     * @param objectMapper reads requests and writes responses
     */
    public AdverseMediaHandler(
            Optional<AdverseMediaSearch> search,
            int lookbackDays,
            int maxArticles,
            ObjectMapper objectMapper) {
        this.search = search;
        this.lookbackDays = lookbackDays;
        this.maxArticles = maxArticles;
        this.objectMapper = objectMapper;
    }

    /** Asks the news index on a worker thread, since a search can take seconds. */
    public void handle(RoutingContext ctx) {
        if (search.isEmpty()) {
            writeError(ctx, 503, "Adverse media is off. Set SIEVE_ADVERSE_MEDIA_ENABLED=true.");
            return;
        }
        byte[] requestBody = ctx.body().buffer().getBytes();
        ctx.vertx()
                .executeBlocking(() -> search(requestBody), false)
                .onSuccess(
                        json ->
                                ctx.response()
                                        .setStatusCode(200)
                                        .putHeader("content-type", CONTENT_TYPE_JSON)
                                        .putHeader("content-length", String.valueOf(json.length))
                                        .end(Buffer.buffer(json)))
                .onFailure(
                        e -> {
                            if (e instanceof IllegalArgumentException
                                    || e instanceof ClassCastException
                                    || e instanceof NullPointerException) {
                                writeError(ctx, 400, String.valueOf(e.getMessage()));
                            } else {
                                log.error("Adverse media search failed", e);
                                writeError(ctx, 500, String.valueOf(e.getMessage()));
                            }
                        });
    }

    @SuppressWarnings("unchecked")
    private byte[] search(byte[] requestBody) throws java.io.IOException {
        Map<String, Object> body = objectMapper.readValue(requestBody, Map.class);
        Object name = body.get("name");
        if (!(name instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        int days = number(body.get("lookbackDays"), lookbackDays);
        if (days < 1 || days > 90) {
            throw new IllegalArgumentException("lookbackDays must be between 1 and 90");
        }
        AdverseMediaQuery query =
                new AdverseMediaQuery(
                        text, Duration.ofDays(days), number(body.get("maxArticles"), maxArticles));
        return objectMapper.writeValueAsBytes(toMap(search.orElseThrow().search(query)));
    }

    private static int number(Object value, int fallback) {
        return value instanceof Number n ? n.intValue() : fallback;
    }

    static Map<String, Object> toMap(AdverseMediaReport report) {
        List<Map<String, Object>> articles =
                report.articles().stream().map(AdverseMediaHandler::toMap).toList();
        Map<String, Object> map = new LinkedHashMap<>(9);
        map.put("name", report.name());
        map.put("index", report.index());
        map.put("indexQuery", report.indexQuery());
        map.put("status", report.status().name());
        map.put("detail", report.detail().orElse(null));
        map.put("totalArticles", articles.size());
        map.put("articles", articles);
        map.put("searchedAt", report.searchedAt());
        map.put("notice", NOTICE);
        return map;
    }

    private static Map<String, Object> toMap(MediaArticle article) {
        Map<String, Object> map = new LinkedHashMap<>(8);
        map.put("url", article.url());
        map.put("title", article.title());
        map.put("domain", article.domain());
        map.put("language", article.language());
        map.put("sourceCountry", article.sourceCountry().orElse(null));
        map.put("seenAt", article.seenAt());
        map.put("adverseTerms", article.adverseTerms());
        map.put("mentionedAs", article.mentionedAs().orElse(null));
        return map;
    }

    private static void writeError(RoutingContext ctx, int status, String message) {
        ctx.response()
                .setStatusCode(status)
                .putHeader("content-type", CONTENT_TYPE_JSON)
                .end("{\"error\":\"" + message.replace("\"", "'") + "\"}");
    }
}
