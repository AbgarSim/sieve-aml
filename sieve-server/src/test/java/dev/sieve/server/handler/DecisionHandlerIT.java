package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.decision.AlertDecisions;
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
 * Alert decisions on the Vert.x server against a real PostgreSQL database: the Spring server's
 * paths, fields and rules. Set {@code SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and
 * {@code SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI provides one.
 */
class DecisionHandlerIT {

    private static final String TOKEN = "s3cret";

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private Vertx vertx;
    private StoreDatabase database;
    private int port;

    @BeforeEach
    void setUp() {
        String url = System.getenv("SIEVE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "SIEVE_TEST_DB_URL is not set");
        String user = System.getenv("SIEVE_TEST_DB_USER");
        String password = System.getenv("SIEVE_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url, user, password).cleanDisabled(false).load().clean();
        database = StoreDatabase.connect(url, user, password);
        vertx = Vertx.vertx();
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

    private void start(String secondReview) throws Exception {
        EntityIndex index = new InMemoryEntityIndex();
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
        AlertDecisionStore store = new AlertDecisionStore(database.jdbc());
        AlertDecisions decisions =
                new AlertDecisions(store, trail, recorder, index, secondReview, json);
        ScreeningHandler screening =
                new ScreeningHandler(
                                engine,
                                index,
                                json,
                                new ServerConfig(0, 0.80, 50, 1000, false, false, false, false),
                                ScreeningAuditEmitter.noop())
                        .withAudit(recorder)
                        .withDecisions(decisions);
        DecisionHandler handler =
                new DecisionHandler(Optional.of(decisions), Optional.of(store), TOKEN, json);

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/screen").handler(screening::handle);
        router.post("/api/v1/screen/batch").handler(screening::handleBatch);
        router.post("/api/v1/decisions").handler(handler::handleDecide);
        router.get("/api/v1/decisions").handler(handler::handleList);
        router.get("/api/v1/decisions/:id").handler(handler::handleGet);
        router.post("/api/v1/decisions/:id/review").handler(handler::handleReview);
        port =
                vertx.createHttpServer()
                        .requestHandler(router)
                        .listen(0)
                        .toCompletionStage()
                        .toCompletableFuture()
                        .get(10, TimeUnit.SECONDS)
                        .actualPort();
    }

    private record Answer(int status, Map<String, Object> body) {}

    @SuppressWarnings("unchecked")
    private Answer call(String method, String path, String actor, String token, String body)
            throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("X-Sieve-Reference", "case-42")
                        .header("content-type", "application/json")
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(body));
        if (actor != null) {
            request.header("X-Sieve-Actor", actor);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<byte[]> response =
                http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new Answer(response.statusCode(), json.readValue(response.body(), Map.class));
    }

    private String screen() throws Exception {
        Answer a =
                call(
                        "POST",
                        "/api/v1/screen",
                        "alice",
                        null,
                        "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}");
        assertThat(a.status()).isEqualTo(200);
        assertThat(a.body()).containsEntry("openMatches", 1);
        return (String) a.body().get("auditId");
    }

    private static String decision(String auditId, String what) {
        return "{\"auditId\":\""
                + auditId
                + "\",\"list\":\"OFAC_SDN\",\"entityId\":\"TEST-001\",\"decision\":\""
                + what
                + "\",\"note\":\"Date of birth does not match\"}";
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldClearAHitForTheCustomersLaterScreenings() throws Exception {
        start("none");
        String auditId = screen();

        Answer decided =
                call("POST", "/api/v1/decisions", "alice", TOKEN, decision(auditId, "CLEARED"));
        assertThat(decided.status()).isEqualTo(201);
        assertThat(decided.body())
                .containsEntry("status", "IN_FORCE")
                .containsEntry("reference", "case-42")
                .containsEntry("decidedBy", "alice");

        Answer again =
                call(
                        "POST",
                        "/api/v1/screen",
                        "alice",
                        null,
                        "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}");
        assertThat(again.body()).containsEntry("openMatches", 0);
        Map<String, Object> hit = ((List<Map<String, Object>>) again.body().get("results")).get(0);
        assertThat((Map<String, Object>) hit.get("decision"))
                .containsEntry("decision", "CLEARED")
                .containsEntry("recordChanged", false);

        Answer batch =
                call(
                        "POST",
                        "/api/v1/screen/batch",
                        "alice",
                        null,
                        "{\"requests\":[{\"name\":\"Vladimir Putin\",\"threshold\":0.5}]}");
        Map<String, Object> item = ((List<Map<String, Object>>) batch.body().get("results")).get(0);
        assertThat(item).containsEntry("openMatches", 0);

        Answer listed = call("GET", "/api/v1/decisions?reference=case-42", null, TOKEN, null);
        assertThat((List<?>) listed.body().get("decisions")).hasSize(1);
        assertThat(listed.body().get("next")).isNull();

        Answer one =
                call("GET", "/api/v1/decisions/" + decided.body().get("id"), null, TOKEN, null);
        assertThat(one.status()).isEqualTo(200);
        assertThat(one.body()).containsEntry("decision", "CLEARED");
    }

    @Test
    void shouldWaitForASecondReviewerWhenAsked() throws Exception {
        start("cleared");
        String auditId = screen();
        Answer decided =
                call("POST", "/api/v1/decisions", "alice", TOKEN, decision(auditId, "CLEARED"));
        assertThat(decided.body()).containsEntry("status", "PENDING");
        String review = "/api/v1/decisions/" + decided.body().get("id") + "/review";

        assertThat(call("POST", review, "Alice", TOKEN, "{\"approved\":true}").status())
                .isEqualTo(409);
        Answer approved = call("POST", review, "bob", TOKEN, "{\"approved\":true}");
        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.body()).containsEntry("status", "IN_FORCE");
        assertThat(call("POST", review, "carol", TOKEN, "{\"approved\":false}").status())
                .isEqualTo(409);
    }

    @Test
    void shouldRefuseBadRequests() throws Exception {
        start("none");
        String auditId = screen();
        assertThat(call("POST", "/api/v1/decisions", "alice", null, decision(auditId, "CLEARED")))
                .extracting(Answer::status)
                .isEqualTo(401);
        assertThat(call("POST", "/api/v1/decisions", null, TOKEN, decision(auditId, "CLEARED")))
                .extracting(Answer::status)
                .isEqualTo(400);
        assertThat(call("POST", "/api/v1/decisions", "alice", TOKEN, decision(auditId, "MAYBE")))
                .extracting(Answer::status)
                .isEqualTo(400);
        assertThat(
                        call(
                                "POST",
                                "/api/v1/decisions",
                                "alice",
                                TOKEN,
                                decision("00000000-0000-0000-0000-000000000000", "CLEARED")))
                .extracting(Answer::status)
                .isEqualTo(404);
        assertThat(call("POST", "/api/v1/decisions", "alice", TOKEN, "{\"list\":\"OFAC_SDN\"}"))
                .extracting(Answer::status)
                .isEqualTo(400);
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
                Instant.now());
    }
}
