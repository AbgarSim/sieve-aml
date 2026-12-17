package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.address.AddressMatchService;
import dev.sieve.address.AddressNormalizer;
import dev.sieve.core.audit.ScreeningAuditEmitter;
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
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.ListMetadata;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.server.ServerConfig;
import dev.sieve.server.SieveServer;
import dev.sieve.store.StoreDatabase;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.audit.ScreeningReplayer;
import dev.sieve.store.revision.EntityRevisionStore;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Re-running stored screenings on the Vert.x server against a real PostgreSQL database: the records
 * of each dataset version are kept as lists load, and a re-run rebuilds the version the screening
 * used. Set {@code SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and {@code
 * SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI provides one.
 */
class ReplayHandlerIT {

    private static final String TOKEN = "s3cret";

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private final List<SanctionedEntity> listed = new ArrayList<>();
    private Vertx vertx;
    private StoreDatabase database;
    private IngestionOrchestrator orchestrator;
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
        EntityRevisionStore revisions =
                new EntityRevisionStore(database.jdbc(), database.transactions(), json);
        orchestrator =
                new IngestionOrchestrator(List.of(new Listed()))
                        .withDatasetVersions(new DatasetVersions(null))
                        .onDatasetVersion(revisions::recordOrSeed);
        MatchEngine engine = engine();
        AuditTrail trail = new AuditTrail(database.jdbc(), database.transactions());
        AuditRecorder recorder =
                new AuditRecorder(
                        trail,
                        index,
                        engine,
                        json,
                        "test",
                        orchestrator.datasetVersions().orElseThrow());
        AddressNormalizer normalizer = new AddressNormalizer();
        normalizer.init();
        ScreeningReplayer replayer =
                new ScreeningReplayer(
                        revisions,
                        (request, threshold) ->
                                ScreeningHandler.nameRequest(
                                        json.readValue(
                                                request,
                                                new TypeReference<Map<String, Object>>() {}),
                                        threshold),
                        ReplayHandlerIT::engine,
                        null,
                        50,
                        10,
                        recorder,
                        json,
                        new AddressMatchService(normalizer));
        ScreeningHandler screening =
                new ScreeningHandler(
                                engine,
                                index,
                                json,
                                new ServerConfig(0, 0.80, 50, 1000, false, false, false, false),
                                ScreeningAuditEmitter.noop())
                        .withAudit(recorder);
        AuditHandler audit = new AuditHandler(Optional.of(trail), TOKEN, json).withReplay(replayer);

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/screen").handler(screening::handle);
        router.post("/api/v1/audit/:id/replay").handler(audit::handleReplay);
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

    private static MatchEngine engine() {
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        return new CompositeMatchEngine(
                List.of(new ExactMatchEngine(cache, ngrams), new FuzzyMatchEngine(cache, ngrams)));
    }

    private final class Listed implements ListProvider {

        @Override
        public ListSource source() {
            return ListSource.OFAC_SDN;
        }

        @Override
        public ListMetadata metadata() {
            return new ListMetadata(
                    ListSource.OFAC_SDN,
                    Instant.EPOCH,
                    null,
                    "hash",
                    URI.create("https://example.test/sdn"),
                    listed.size());
        }

        @Override
        public List<SanctionedEntity> fetch() {
            return List.copyOf(listed);
        }

        @Override
        public boolean hasUpdates(ListMetadata previousMetadata) {
            return true;
        }
    }

    private record Answer(int status, Map<String, Object> body) {}

    @SuppressWarnings("unchecked")
    private Answer post(String path, String token, String body) throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("content-type", "application/json")
                        .POST(
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<byte[]> response =
                http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new Answer(response.statusCode(), json.readValue(response.body(), Map.class));
    }

    private String screen() throws Exception {
        Answer a = post("/api/v1/screen", null, "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}");
        assertThat(a.status()).isEqualTo(200);
        return (String) a.body().get("auditId");
    }

    @Test
    void shouldReRunAScreeningOnTheDataItUsedAfterTheListChanged() throws Exception {
        listed.add(entity("TEST-001", "PUTIN, Vladimir Vladimirovich"));
        orchestrator.ingest(index);
        String first = screen();

        listed.add(entity("TEST-002", "PUTIN, Vladimir"));
        orchestrator.ingest(index);

        Answer replay = post("/api/v1/audit/" + first + "/replay", TOKEN, null);
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.body())
                .containsEntry("replayed", true)
                .containsEntry("datasetReproduced", true)
                .containsEntry("records", 1)
                .containsEntry("sameResults", true);
        assertThat((String) replay.body().get("datasetVersion")).startsWith("v1:");

        String second = screen();
        Answer again = post("/api/v1/audit/" + second + "/replay", TOKEN, null);
        assertThat(again.body())
                .containsEntry("datasetReproduced", true)
                .containsEntry("records", 2)
                .containsEntry("sameResults", true);
        assertThat((String) again.body().get("datasetVersion")).startsWith("v2:");
    }

    @Test
    void shouldAnswer404ForAnUnknownScreeningAnd401WithoutTheToken() throws Exception {
        String id = "00000000-0000-0000-0000-000000000000";
        assertThat(post("/api/v1/audit/" + id + "/replay", TOKEN, null).status()).isEqualTo(404);
        assertThat(post("/api/v1/audit/" + id + "/replay", null, null).status()).isEqualTo(401);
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
