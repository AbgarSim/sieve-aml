package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
import dev.sieve.ingest.dataset.DataQuality;
import dev.sieve.server.SieveServer;
import dev.sieve.store.StoreDatabase;
import dev.sieve.store.quality.QualityChecker;
import dev.sieve.store.quality.QualityStore;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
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
 * Data quality reports on the Vert.x server against a real PostgreSQL database. Set {@code
 * SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and {@code SIEVE_TEST_DB_PASSWORD}) to an
 * empty database to run it; CI provides one.
 */
class QualityHandlerIT {

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private Vertx vertx;
    private StoreDatabase database;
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

        QualityStore store = new QualityStore(database.jdbc(), json);
        EntityIndex index = new InMemoryEntityIndex();
        index.add(entity("1", "PETROV, Ivan"));
        index.add(entity("2", "2"));
        new QualityChecker(new DataQuality(), store, null).checkAllIfEmpty(1, index);

        QualityHandler handler = new QualityHandler(Optional.of(store), json);
        Router router = Router.router(vertx);
        router.get("/api/v1/quality").handler(handler::handleLatest);
        router.get("/api/v1/datasets/:number/quality").handler(handler::handleVersion);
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

    private HttpResponse<byte[]> get(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldServeTheLatestReportsAndThoseOfAVersion() throws Exception {
        Map<String, Object> summary = json.readValue(get("/api/v1/quality").body(), Map.class);
        assertThat(summary).containsEntry("passed", false);
        assertThat((List<String>) summary.get("failing")).containsExactly("OFAC_SDN");
        assertThat((List<?>) summary.get("lists")).hasSize(1);

        List<Map<String, Object>> v1 =
                json.readValue(get("/api/v1/datasets/1/quality").body(), List.class);
        assertThat(v1).extracting(r -> r.get("source")).containsExactly("OFAC_SDN");
        assertThat(json.readValue(get("/api/v1/datasets/2/quality").body(), List.class)).isEmpty();
        assertThat(get("/api/v1/datasets/x/quality").statusCode()).isEqualTo(400);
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
