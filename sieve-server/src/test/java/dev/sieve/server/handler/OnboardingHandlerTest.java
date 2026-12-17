package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.server.SieveServer;
import dev.sieve.store.onboarding.OnboardingApi;
import dev.sieve.store.onboarding.OnboardingCaseStore;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The onboarding scan on the Vert.x server: the Spring server's request, response and cases. */
class OnboardingHandlerTest {

    @TempDir Path dir;

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private Vertx vertx;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        vertx = Vertx.vertx();
        EntityIndex index = new InMemoryEntityIndex();
        index.add(entity("TEST-001", "PUTIN, Vladimir Vladimirovich"));
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        OnboardingApi api =
                new OnboardingApi(
                        new CompositeMatchEngine(
                                List.of(
                                        new ExactMatchEngine(cache, ngrams),
                                        new FuzzyMatchEngine(cache, ngrams))),
                        index,
                        0.8,
                        10,
                        new OnboardingCaseStore(dir.resolve("cases.jsonl").toString(), json),
                        null);
        OnboardingHandler handler = new OnboardingHandler(api, json);
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/onboarding/screen").handler(handler::handleScreen);
        router.get("/api/v1/onboarding/cases/:caseId").handler(handler::handleCase);
        port =
                vertx.createHttpServer()
                        .requestHandler(router)
                        .listen(0)
                        .toCompletionStage()
                        .toCompletableFuture()
                        .get(10, TimeUnit.SECONDS)
                        .actualPort();
    }

    @AfterEach
    void tearDown() {
        vertx.close().toCompletionStage().toCompletableFuture().join();
    }

    private record Answer(int status, Map<String, Object> body) {}

    @SuppressWarnings("unchecked")
    private Answer call(String method, String path, String body) throws Exception {
        HttpResponse<byte[]> response =
                http.send(
                        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                                .header("content-type", "application/json")
                                .method(
                                        method,
                                        body == null
                                                ? HttpRequest.BodyPublishers.noBody()
                                                : HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        return new Answer(response.statusCode(), json.readValue(response.body(), Map.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldScreenACustomerAndKeepTheCase() throws Exception {
        Answer scan =
                call(
                        "POST",
                        "/api/v1/onboarding/screen",
                        "{\"customer\":{\"name\":\"Vladimir Putin\"},\"threshold\":0.5}");
        assertThat(scan.status()).isEqualTo(200);
        assertThat(scan.body()).containsKeys("caseId", "verdict", "parties", "dataset");
        assertThat(scan.body().get("verdict")).isNotEqualTo("clear");
        Map<String, Object> customer =
                ((List<Map<String, Object>>) scan.body().get("parties")).get(0);
        assertThat((List<?>) customer.get("hits")).isNotEmpty();

        Answer stored = call("GET", "/api/v1/onboarding/cases/" + scan.body().get("caseId"), null);
        assertThat(stored.status()).isEqualTo(200);
        assertThat(stored.body()).containsEntry("caseId", scan.body().get("caseId"));
        assertThat(stored.body()).containsKeys("request", "result");
    }

    @Test
    void shouldRefuseRequestsWithoutACustomerName() throws Exception {
        assertThat(call("POST", "/api/v1/onboarding/screen", "{\"customer\":{}}").status())
                .isEqualTo(400);
        assertThat(call("POST", "/api/v1/onboarding/screen", "{}").status()).isEqualTo(400);
        assertThat(call("GET", "/api/v1/onboarding/cases/none", null).status()).isEqualTo(404);
    }

    private static SanctionedEntity entity(String id, String name) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH);
    }
}
