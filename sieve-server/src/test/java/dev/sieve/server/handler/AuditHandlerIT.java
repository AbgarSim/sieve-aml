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
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.RequestOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * The Vert.x server's audit trail against a real PostgreSQL database: the same schema and records
 * as the Spring server. Set {@code SIEVE_TEST_DB_URL} (with {@code SIEVE_TEST_DB_USER} and {@code
 * SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI provides one.
 */
@ExtendWith(VertxExtension.class)
class AuditHandlerIT {

    private static final String TOKEN = "s3cret";

    private final ObjectMapper json = SieveServer.createObjectMapper();
    private StoreDatabase database;
    private int port;

    @BeforeEach
    void setUp(Vertx vertx, VertxTestContext context) {
        String url = System.getenv("SIEVE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "SIEVE_TEST_DB_URL is not set");
        String user = System.getenv("SIEVE_TEST_DB_USER");
        String password = System.getenv("SIEVE_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url, user, password).cleanDisabled(false).load().clean();
        database = StoreDatabase.connect(url, user, password);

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
        ScreeningHandler screening =
                new ScreeningHandler(
                                engine,
                                index,
                                json,
                                new ServerConfig(0, 0.80, 50, 1000, false, false, false, false),
                                ScreeningAuditEmitter.noop())
                        .withAudit(recorder);
        AuditHandler audit = new AuditHandler(Optional.of(trail), TOKEN, json);

        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.post("/api/v1/screen").handler(screening::handle);
        router.get("/api/v1/audit").handler(audit::handleList);
        router.get("/api/v1/audit/verify").handler(audit::handleVerify);
        router.get("/api/v1/audit/:id").handler(audit::handleGet);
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

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private Future<HttpClientResponse> call(
            Vertx vertx, HttpMethod method, String path, String token, String body) {
        RequestOptions options =
                new RequestOptions()
                        .setMethod(method)
                        .setPort(port)
                        .setHost("localhost")
                        .setURI(path)
                        .putHeader("X-Sieve-Actor", "analyst-7")
                        .putHeader("X-Sieve-Reference", "case-42");
        if (token != null) {
            options.putHeader("Authorization", "Bearer " + token);
        }
        return vertx.createHttpClient()
                .request(options)
                .compose(
                        req ->
                                body == null
                                        ? req.send()
                                        : req.putHeader("content-type", "application/json")
                                                .send(Buffer.buffer(body)));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(Buffer body) throws Exception {
        return json.readValue(body.getBytes(), Map.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldStoreScreeningAndServeItBackWhenTokenIsGiven(Vertx vertx, VertxTestContext context)
            throws Exception {
        call(
                        vertx,
                        HttpMethod.POST,
                        "/api/v1/screen",
                        null,
                        "{\"name\":\"Vladimir Putin\",\"threshold\":0.5}")
                .compose(HttpClientResponse::body)
                .compose(
                        screened -> {
                            String auditId;
                            try {
                                auditId = (String) read(screened).get("auditId");
                            } catch (Exception e) {
                                return Future.failedFuture(e);
                            }
                            context.verify(() -> assertThat(auditId).isNotBlank());
                            return call(
                                            vertx,
                                            HttpMethod.GET,
                                            "/api/v1/audit/" + auditId,
                                            TOKEN,
                                            null)
                                    .compose(HttpClientResponse::body);
                        })
                .compose(
                        stored -> {
                            context.verify(
                                    () -> {
                                        Map<String, Object> record = read(stored);
                                        assertThat(record)
                                                .containsEntry("kind", "NAME")
                                                .containsEntry("query", "Vladimir Putin")
                                                .containsEntry("outcome", "MATCH")
                                                .containsEntry("actor", "analyst-7")
                                                .containsEntry("reference", "case-42")
                                                .containsEntry("seq", 1);
                                        assertThat((String) record.get("algorithmVersion"))
                                                .startsWith("sieve test ");
                                    });
                            return call(vertx, HttpMethod.GET, "/api/v1/audit/verify", TOKEN, null)
                                    .compose(HttpClientResponse::body);
                        })
                .onSuccess(
                        verified ->
                                context.verify(
                                        () -> {
                                            Map<String, Object> result = read(verified);
                                            assertThat(result.get("intact")).isEqualTo(true);
                                            assertThat(result.get("records")).isEqualTo(1);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(10, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void shouldRefuseReadsWithoutTheRightToken(Vertx vertx, VertxTestContext context)
            throws Exception {
        call(vertx, HttpMethod.GET, "/api/v1/audit", null, null)
                .compose(
                        none -> {
                            context.verify(() -> assertThat(none.statusCode()).isEqualTo(401));
                            return call(vertx, HttpMethod.GET, "/api/v1/audit", "wrong", null);
                        })
                .compose(
                        wrong -> {
                            context.verify(() -> assertThat(wrong.statusCode()).isEqualTo(401));
                            return call(vertx, HttpMethod.GET, "/api/v1/audit", TOKEN, null);
                        })
                .onSuccess(
                        right ->
                                context.verify(
                                        () -> {
                                            assertThat(right.statusCode()).isEqualTo(200);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(10, TimeUnit.SECONDS)).isTrue();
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
