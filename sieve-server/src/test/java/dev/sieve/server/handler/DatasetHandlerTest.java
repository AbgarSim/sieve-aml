package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.dataset.DatasetApi;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.ingest.eu.EuConsolidatedProvider;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@ExtendWith(VertxExtension.class)
class DatasetHandlerTest {

    private int port;

    @BeforeEach
    void setUp(Vertx vertx, VertxTestContext context) {
        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(new EuConsolidatedProvider()))
                        .withDatasetVersions(new DatasetVersions((Path) null));
        DatasetHandler handler =
                new DatasetHandler(
                        new DatasetApi(orchestrator),
                        dev.sieve.server.SieveServer.createObjectMapper());
        Router router = Router.router(vertx);
        router.get("/api/v1/datasets").handler(handler::handleDatasets);
        router.get("/api/v1/datasets/:number").handler(handler::handleDataset);
        router.get("/api/v1/changes").handler(handler::handleChanges);
        router.get("/api/v1/alerts").handler(handler::handleAlerts);
        vertx.createHttpServer()
                .requestHandler(router)
                .listen(0)
                .onSuccess(
                        server -> {
                            port = server.actualPort();
                            context.completeNow();
                        })
                .onFailure(context::failNow);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "/api/v1/datasets | 200 | []",
                "/api/v1/changes?since=0 | 200 | []",
                "/api/v1/alerts | 200 | []",
                "/api/v1/datasets/7 | 404 | {\"error\":\"Unknown dataset version 7\"}",
                "/api/v1/datasets/x | 400 | {\"error\":\"number must be a whole number\"}",
                "/api/v1/changes?since=x | 400 | {\"error\":\"since and limit must be whole numbers\"}"
            })
    void shouldAnswerWhenNoVersionIsRecordedYet(
            String path, int status, String body, Vertx vertx, VertxTestContext context)
            throws Exception {
        vertx.createHttpClient()
                .request(HttpMethod.GET, port, "localhost", path)
                .compose(req -> req.send())
                .onSuccess(
                        response ->
                                response.body()
                                        .onSuccess(
                                                bytes ->
                                                        context.verify(
                                                                () -> {
                                                                    assertThat(
                                                                                    response
                                                                                            .statusCode())
                                                                            .isEqualTo(status);
                                                                    assertThat(bytes.toString())
                                                                            .isEqualTo(body);
                                                                    context.completeNow();
                                                                })))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }
}
