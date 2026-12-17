package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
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
import dev.sieve.store.StoreDatabase;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.monitoring.MonitoringStore;
import dev.sieve.store.monitoring.PortfolioMonitor;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Customer monitoring on the Vert.x server against a real PostgreSQL database: the Spring server's
 * paths, fields and rules. Set {@code SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and
 * {@code SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI provides one.
 */
class MonitoringHandlerIT {

    private static final String TOKEN = "s3cret";

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private Vertx vertx;
    private StoreDatabase database;
    private EntityIndex index;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getenv("SIEVE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "SIEVE_TEST_DB_URL is not set");
        String user = System.getenv("SIEVE_TEST_DB_USER");
        String password = System.getenv("SIEVE_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url, user, password).cleanDisabled(false).load().clean();
        database = StoreDatabase.connect(url, user, password);
        vertx = Vertx.vertx();

        index = new InMemoryEntityIndex();
        index.add(entity("TEST-001", "PUTIN, Vladimir Vladimirovich"));
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        MatchEngine engine =
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(cache, ngrams),
                                new FuzzyMatchEngine(cache, ngrams)));
        AuditTrail trail = new AuditTrail(database.jdbc(), database.transactions());
        AuditRecorder recorder = new AuditRecorder(trail, index, engine, json, "test", null);
        MonitoringStore store = new MonitoringStore(database.jdbc(), database.transactions(), json);
        PortfolioMonitor monitor =
                new PortfolioMonitor(
                        store,
                        engine,
                        index,
                        request ->
                                ScreeningHandler.nameRequest(
                                        request,
                                        request.get("threshold") instanceof Number n
                                                ? n.doubleValue()
                                                : 0.8),
                        50,
                        true,
                        recorder,
                        null,
                        null,
                        null);
        MonitoringHandler handler =
                new MonitoringHandler(Optional.of(monitor), Optional.of(store), false, TOKEN, json);

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.get("/api/v1/monitoring/customers").handler(handler::handleList);
        router.put("/api/v1/monitoring/customers/:reference").handler(handler::handlePut);
        router.get("/api/v1/monitoring/customers/:reference").handler(handler::handleGet);
        router.delete("/api/v1/monitoring/customers/:reference").handler(handler::handleDelete);
        router.get("/api/v1/monitoring/events").handler(handler::handleEvents);
        router.post("/api/v1/monitoring/run").handler(handler::handleRun);
        router.get("/api/v1/monitoring/status").handler(handler::handleStatus);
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
        if (vertx != null) {
            vertx.close().toCompletionStage().toCompletableFuture().join();
        }
        if (database != null) {
            database.close();
        }
    }

    private record Answer(int status, Map<String, Object> body) {}

    @SuppressWarnings("unchecked")
    private Answer call(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("content-type", "application/json")
                        .header("X-Sieve-Actor", "alice")
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<byte[]> response =
                http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        byte[] bytes = response.body();
        return new Answer(
                response.statusCode(),
                bytes.length == 0 ? Map.of() : json.readValue(bytes, Map.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMonitorACustomerAndLogWhatChanges() throws Exception {
        String body = "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}";
        Answer added = call("PUT", "/api/v1/monitoring/customers/C-1", TOKEN, body);
        assertThat(added.status()).isEqualTo(201);
        assertThat((Map<String, Object>) added.body().get("customer"))
                .containsEntry("reference", "C-1")
                .containsEntry("addedBy", "alice");
        assertThat((List<?>) added.body().get("hits")).hasSize(1);
        assertThat((List<Map<String, Object>>) added.body().get("changes"))
                .extracting(c -> c.get("change"))
                .containsExactly("NEW");

        assertThat(call("PUT", "/api/v1/monitoring/customers/C-1", TOKEN, body).status())
                .isEqualTo(200);

        index.add(entity("TEST-002", "PUTIN, Vladimir"));
        Answer run = call("POST", "/api/v1/monitoring/run", TOKEN, null);
        assertThat(run.status()).isEqualTo(200);
        assertThat(run.body()).containsEntry("cause", "MANUAL").containsEntry("screened", 1);
        assertThat((List<Map<String, Object>>) run.body().get("changes"))
                .extracting(c -> c.get("entityId"))
                .containsExactly("TEST-002");

        Answer events = call("GET", "/api/v1/monitoring/events?reference=C-1", TOKEN, null);
        assertThat((List<?>) events.body().get("events")).hasSize(2);

        Answer status = call("GET", "/api/v1/monitoring/status", TOKEN, null);
        assertThat(status.body()).containsEntry("enabled", true).containsEntry("customers", 1);
        assertThat((Map<String, Object>) status.body().get("lastRun")).containsEntry("changes", 1);

        Answer one = call("GET", "/api/v1/monitoring/customers/C-1", TOKEN, null);
        assertThat((List<?>) one.body().get("hits")).hasSize(2);
        assertThat(one.body()).doesNotContainKey("changes");
        assertThat(
                        (List<?>)
                                call("GET", "/api/v1/monitoring/customers", TOKEN, null)
                                        .body()
                                        .get("customers"))
                .hasSize(1);

        assertThat(call("DELETE", "/api/v1/monitoring/customers/C-1", TOKEN, null).status())
                .isEqualTo(204);
        assertThat(call("GET", "/api/v1/monitoring/customers/C-1", TOKEN, null).status())
                .isEqualTo(404);
    }

    @Test
    void shouldRefuseBadRequestsAndMissingTokens() throws Exception {
        assertThat(call("GET", "/api/v1/monitoring/status", null, null).status()).isEqualTo(401);
        assertThat(call("PUT", "/api/v1/monitoring/customers/C-1", TOKEN, "{}").status())
                .isEqualTo(400);
        assertThat(
                        call(
                                        "PUT",
                                        "/api/v1/monitoring/customers/C-1",
                                        TOKEN,
                                        "{\"name\":\"X\",\"threshold\":2}")
                                .status())
                .isEqualTo(400);
        assertThat(call("DELETE", "/api/v1/monitoring/customers/none", TOKEN, null).status())
                .isEqualTo(404);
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
