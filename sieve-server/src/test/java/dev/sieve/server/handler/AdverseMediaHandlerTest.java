package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.media.AdverseMediaReport;
import dev.sieve.core.media.AdverseMediaSearch;
import dev.sieve.server.SieveServer;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(VertxExtension.class)
class AdverseMediaHandlerTest {

    private final ObjectMapper json = SieveServer.createObjectMapper();

    private Future<Integer> start(Vertx vertx, Optional<AdverseMediaSearch> search) {
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/adverse-media")
                .handler(new AdverseMediaHandler(search, 90, 25, json)::handle);
        return vertx.createHttpServer()
                .requestHandler(router)
                .listen(0)
                .map(server -> server.actualPort());
    }

    private static Future<HttpClientResponse> post(Vertx vertx, int port, String body) {
        return vertx.createHttpClient()
                .request(HttpMethod.POST, port, "localhost", "/api/v1/adverse-media")
                .compose(
                        req ->
                                req.putHeader("content-type", "application/json")
                                        .send(Buffer.buffer(body)));
    }

    @Test
    void shouldAnswer503WhenAdverseMediaIsOff(Vertx vertx, VertxTestContext context)
            throws Exception {
        start(vertx, Optional.empty())
                .compose(port -> post(vertx, port, "{\"name\":\"Viktor Bout\"}"))
                .onSuccess(
                        response ->
                                context.verify(
                                        () -> {
                                            assertThat(response.statusCode()).isEqualTo(503);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAnswerWithSpringFieldsAndRequestedWindowWhenOn(Vertx vertx, VertxTestContext context)
            throws Exception {
        AtomicReference<Long> askedDays = new AtomicReference<>();
        AdverseMediaSearch search =
                query -> {
                    askedDays.set(query.lookback().toDays());
                    return new AdverseMediaReport(
                            query.name(),
                            "GDELT GKG",
                            "\"Viktor Bout\"",
                            AdverseMediaReport.Status.OK,
                            List.of(),
                            Instant.parse("2026-12-16T00:00:00Z"),
                            Optional.empty());
                };
        start(vertx, Optional.of(search))
                .compose(
                        port -> post(vertx, port, "{\"name\":\"Viktor Bout\",\"lookbackDays\":30}"))
                .compose(HttpClientResponse::body)
                .onSuccess(
                        body ->
                                context.verify(
                                        () -> {
                                            Map<String, Object> map =
                                                    json.readValue(body.getBytes(), Map.class);
                                            assertThat(map)
                                                    .containsEntry("name", "Viktor Bout")
                                                    .containsEntry("status", "OK")
                                                    .containsEntry("totalArticles", 0)
                                                    .containsEntry(
                                                            "notice", AdverseMediaHandler.NOTICE)
                                                    .containsKeys(
                                                            "index",
                                                            "indexQuery",
                                                            "articles",
                                                            "searchedAt");
                                            assertThat(askedDays.get()).isEqualTo(30L);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void shouldAnswer400WhenNameIsMissing(Vertx vertx, VertxTestContext context) throws Exception {
        AdverseMediaSearch search = query -> null;
        start(vertx, Optional.of(search))
                .compose(port -> post(vertx, port, "{}"))
                .onSuccess(
                        response ->
                                context.verify(
                                        () -> {
                                            assertThat(response.statusCode()).isEqualTo(400);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }
}
