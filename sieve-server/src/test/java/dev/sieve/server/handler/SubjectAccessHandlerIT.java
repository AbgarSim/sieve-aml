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
import dev.sieve.store.monitoring.MonitoringStore;
import dev.sieve.store.subjectaccess.SubjectAccess;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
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
 * Subject access reports on the Vert.x server against a real PostgreSQL database: a screening and a
 * decision stored for a customer come back as items, and a withheld item leaves no trace in the
 * report. Set {@code SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and {@code
 * SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI provides one.
 */
class SubjectAccessHandlerIT {

    private static final String TOKEN = "s3cret";
    private static final String REFERENCE = "case-42";

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private Vertx vertx;
    private StoreDatabase database;
    private AuditTrail trail;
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

        EntityIndex index = new InMemoryEntityIndex();
        index.add(entity("TEST-001", "PUTIN, Vladimir Vladimirovich"));
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        MatchEngine engine =
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(cache, ngrams),
                                new FuzzyMatchEngine(cache, ngrams)));
        trail = new AuditTrail(database.jdbc(), database.transactions());
        AuditRecorder recorder = new AuditRecorder(trail, index, engine, json, "test", null);
        AlertDecisionStore store = new AlertDecisionStore(database.jdbc());
        AlertDecisions decisions = new AlertDecisions(store, trail, recorder, index, "none", json);
        MonitoringStore monitoring =
                new MonitoringStore(database.jdbc(), database.transactions(), json);
        ScreeningHandler screening =
                new ScreeningHandler(
                                engine,
                                index,
                                json,
                                new ServerConfig(0, 0.80, 50, 1000, false, false, false, false),
                                ScreeningAuditEmitter.noop())
                        .withAudit(recorder)
                        .withDecisions(decisions);
        DecisionHandler decisionHandler =
                new DecisionHandler(Optional.of(decisions), Optional.of(store), TOKEN, json);
        SubjectAccessHandler handler =
                new SubjectAccessHandler(
                        Optional.of(
                                new SubjectAccess(
                                        trail,
                                        store,
                                        monitoring,
                                        recorder,
                                        json,
                                        0,
                                        Clock.systemUTC())),
                        TOKEN,
                        json);

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/screen").handler(screening::handle);
        router.post("/api/v1/decisions").handler(decisionHandler::handleDecide);
        router.post("/api/v1/subject-access/items").handler(handler::handleItems);
        router.post("/api/v1/subject-access/report").handler(handler::handleReport);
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

    private record Answer(int status, String contentType, byte[] body) {

        @SuppressWarnings("unchecked")
        Map<String, Object> json(ObjectMapper mapper) throws Exception {
            return mapper.readValue(body, Map.class);
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private Answer call(String path, String token, String body) throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("X-Sieve-Reference", REFERENCE)
                        .header("X-Sieve-Actor", "alice")
                        .header("content-type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        HttpResponse<byte[]> response =
                http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new Answer(
                response.statusCode(),
                response.headers().firstValue("content-type").orElse(""),
                response.body());
    }

    private String decisionId() throws Exception {
        Answer screened =
                call("/api/v1/screen", null, "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}");
        assertThat(screened.status()).isEqualTo(200);
        String auditId = (String) screened.json(json).get("auditId");
        Answer decided =
                call(
                        "/api/v1/decisions",
                        TOKEN,
                        "{\"auditId\":\""
                                + auditId
                                + "\",\"list\":\"OFAC_SDN\",\"entityId\":\"TEST-001\","
                                + "\"decision\":\"CONFIRMED\",\"note\":\"Suspicion reported\"}");
        assertThat(decided.status()).isEqualTo(201);
        return (String) decided.json(json).get("id");
    }

    private static String request(String withhold) {
        return "{\"subjectName\":\"Vladimir Putin\",\"receivedOn\":\"2026-12-10\","
                + "\"references\":[\""
                + REFERENCE
                + "\"],\"withhold\":["
                + (withhold == null ? "" : "\"" + withhold + "\"")
                + "]}";
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldListTheCustomersScreeningAndDecision() throws Exception {
        String decisionId = decisionId();

        Answer items = call("/api/v1/subject-access/items", TOKEN, request(null));

        assertThat(items.status()).isEqualTo(200);
        List<Map<String, Object>> found = (List<Map<String, Object>>) items.json(json).get("items");
        assertThat(found).extracting(i -> i.get("type")).containsExactly("SCREENING", "DECISION");
        assertThat(found.get(1)).containsEntry("id", "decision:" + decisionId);
        assertThat(items.json(json)).containsEntry("dueBy", "2027-01-10");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldLeaveAWithheldDecisionOutAndRecordTheAnswer() throws Exception {
        String decisionId = decisionId();

        Answer made =
                call("/api/v1/subject-access/report", TOKEN, request("decision:" + decisionId));

        assertThat(made.status()).isEqualTo(200);
        Map<String, Object> body = made.json(json);
        String report = json.writeValueAsString(body.get("report"));
        assertThat(report).doesNotContain(decisionId).doesNotContain("Suspicion reported");
        Map<String, Object> internal = (Map<String, Object>) body.get("internal");
        assertThat((List<String>) internal.get("withheld"))
                .containsExactly("decision:" + decisionId);
        String auditId = (String) internal.get("auditId");
        assertThat(auditId).isNotNull();
        assertThat(trail.find(java.util.UUID.fromString(auditId)))
                .hasValueSatisfying(r -> assertThat(r.entry().kind()).isEqualTo("SUBJECT_ACCESS"));

        Answer again = call("/api/v1/subject-access/items", TOKEN, request(null));
        assertThat((List<Map<String, Object>>) again.json(json).get("items")).hasSize(2);
    }

    @Test
    void shouldReturnTheLetterWhenMarkdownIsAsked() throws Exception {
        decisionId();

        Answer letter = call("/api/v1/subject-access/report?format=markdown", TOKEN, request(null));

        assertThat(letter.status()).isEqualTo(200);
        assertThat(letter.contentType()).startsWith("text/markdown");
        assertThat(letter.text())
                .startsWith("> DRAFT")
                .contains("To: Vladimir Putin")
                .contains("Alert confirmed against PUTIN, Vladimir Vladimirovich (OFAC_SDN)");
    }

    @Test
    void shouldRefuseWithoutTheToken() throws Exception {
        assertThat(call("/api/v1/subject-access/report", null, request(null)).status())
                .isEqualTo(401);
    }

    @Test
    void shouldAnswer400ForAnUnknownWithheldItem() throws Exception {
        assertThat(call("/api/v1/subject-access/report", TOKEN, request("decision:nope")).status())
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
