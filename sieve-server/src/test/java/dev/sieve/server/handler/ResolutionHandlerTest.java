package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.core.resolution.FileResolutionDecisionStore;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.resolution.EntityResolutionService;
import dev.sieve.match.resolution.EntityResolver;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(VertxExtension.class)
class ResolutionHandlerTest {

    private final ObjectMapper json = dev.sieve.server.SieveServer.createObjectMapper();
    private int port;

    @BeforeEach
    void setUp(Vertx vertx, VertxTestContext context) {
        EntityIndex index = new InMemoryEntityIndex();
        index.add(entity("ofac-1", ListSource.OFAC_SDN, "DOE, John"));
        index.add(entity("uk-1", ListSource.UK_HMT, "Jane ROE"));
        EntityResolutionService service =
                new EntityResolutionService(
                        index,
                        new EntityResolver(new SimilarityDeduplicator()),
                        new FileResolutionDecisionStore((Path) null),
                        new DeduplicationIndex());
        ResolutionHandler handler = new ResolutionHandler(Optional.of(service), index, json);
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create());
        router.get("/api/v1/resolution/entities/:id").handler(handler::handleEntity);
        router.get("/api/v1/resolution/decisions").handler(handler::handleDecisions);
        router.post("/api/v1/resolution/decisions").handler(handler::handleDecide);
        router.delete("/api/v1/resolution/decisions/:id").handler(handler::handleWithdraw);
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

    private Future<HttpClientResponse> call(
            Vertx vertx, HttpMethod method, String path, String body) {
        return vertx.createHttpClient()
                .request(method, port, "localhost", path)
                .compose(
                        req ->
                                body == null
                                        ? req.send()
                                        : req.putHeader("content-type", "application/json")
                                                .putHeader("X-Sieve-Actor", "analyst-7")
                                                .send(Buffer.buffer(body)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldStoreListAndWithdrawDecisionWhenReviewerMergesTwoRecords(
            Vertx vertx, VertxTestContext context) throws Exception {
        call(
                        vertx,
                        HttpMethod.POST,
                        "/api/v1/resolution/decisions",
                        "{\"kind\":\"merge\",\"entityId\":\"ofac-1\",\"otherEntityId\":\"uk-1\"}")
                .compose(
                        created -> {
                            context.verify(() -> assertThat(created.statusCode()).isEqualTo(201));
                            return created.body();
                        })
                .compose(
                        body -> {
                            Map<String, Object> decision;
                            try {
                                decision = json.readValue(body.getBytes(), Map.class);
                            } catch (Exception e) {
                                return Future.failedFuture(e);
                            }
                            context.verify(
                                    () -> {
                                        assertThat(decision.get("kind")).isEqualTo("MERGE");
                                        assertThat(decision.get("decidedBy"))
                                                .isEqualTo("analyst-7");
                                    });
                            String id = (String) decision.get("id");
                            return call(vertx, HttpMethod.GET, "/api/v1/resolution/decisions", null)
                                    .compose(HttpClientResponse::body)
                                    .compose(
                                            list -> {
                                                context.verify(
                                                        () ->
                                                                assertThat(list.toString())
                                                                        .contains(id));
                                                return call(
                                                        vertx,
                                                        HttpMethod.DELETE,
                                                        "/api/v1/resolution/decisions/" + id,
                                                        null);
                                            });
                        })
                .onSuccess(
                        deleted ->
                                context.verify(
                                        () -> {
                                            assertThat(deleted.statusCode()).isEqualTo(204);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReturnRecordAloneBeforeFirstResolution(Vertx vertx, VertxTestContext context)
            throws Exception {
        call(vertx, HttpMethod.GET, "/api/v1/resolution/entities/ofac-1", null)
                .compose(HttpClientResponse::body)
                .onSuccess(
                        body ->
                                context.verify(
                                        () -> {
                                            Map<String, Object> entity =
                                                    json.readValue(body.getBytes(), Map.class);
                                            assertThat(entity.get("resolvedId"))
                                                    .isEqualTo("entity-ofac-1");
                                            assertThat((List<?>) entity.get("records")).hasSize(1);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void shouldAnswer404ForUnknownRecordAnd400ForUnknownKind(Vertx vertx, VertxTestContext context)
            throws Exception {
        call(vertx, HttpMethod.GET, "/api/v1/resolution/entities/nope", null)
                .compose(
                        missing -> {
                            context.verify(() -> assertThat(missing.statusCode()).isEqualTo(404));
                            return call(
                                    vertx,
                                    HttpMethod.POST,
                                    "/api/v1/resolution/decisions",
                                    "{\"kind\":\"glue\",\"entityId\":\"a\",\"otherEntityId\":\"b\"}");
                        })
                .onSuccess(
                        bad ->
                                context.verify(
                                        () -> {
                                            assertThat(bad.statusCode()).isEqualTo(400);
                                            context.completeNow();
                                        }))
                .onFailure(context::failNow);

        assertThat(context.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
    }

    private static SanctionedEntity entity(String id, ListSource source, String name) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                source,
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
