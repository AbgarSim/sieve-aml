package dev.sieve.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.sieve.address.AddressMatchService;
import dev.sieve.address.AddressNormalizer;
import dev.sieve.core.audit.ScreeningAuditEmitter;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.resolution.FileResolutionDecisionStore;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.IngestionReport;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.ProviderRegistry;
import dev.sieve.ingest.pep.PublicFunctionCatalog;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.EvidenceWeights;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.match.PhoneticMatchEngine;
import dev.sieve.match.TokenMatchEngine;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.resolution.EntityResolutionService;
import dev.sieve.match.resolution.EntityResolver;
import dev.sieve.server.handler.AddressScreeningHandler;
import dev.sieve.server.handler.HealthHandler;
import dev.sieve.server.handler.ListHandler;
import dev.sieve.server.handler.PublicFunctionHandler;
import dev.sieve.server.handler.RiskHandler;
import dev.sieve.server.handler.ScreeningHandler;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * High-performance Vert.x-based sanctions screening server.
 *
 * <p>Uses Netty event loops for I/O and direct method dispatch for request handling. No reflection,
 * no annotation processing, no component scanning — just raw speed.
 *
 * <p>Usage:
 *
 * <pre>
 *   java -jar sieve-server.jar                          # defaults: port 8080
 *   java -jar sieve-server.jar --port 9090              # custom port
 *   java -jar sieve-server.jar --threshold 0.85         # custom default threshold
 * </pre>
 */
public final class SieveServer {

    private static final Logger log = LoggerFactory.getLogger(SieveServer.class);

    private SieveServer() {}

    public static void main(String[] args) {
        ServerConfig config = ServerConfig.fromArgs(args);
        ObjectMapper objectMapper = createObjectMapper();

        // Build core components
        EntityIndex entityIndex = new InMemoryEntityIndex();
        DeduplicationIndex entityResolution = new DeduplicationIndex();
        MatchEngine matchEngine = createMatchEngine();
        if (envFlag("SIEVE_RESOLUTION_ENABLED", true)) {
            matchEngine = new DeduplicatingMatchEngine(matchEngine, entityResolution);
            String file = System.getenv("SIEVE_RESOLUTION_DECISIONS");
            EntityResolutionService resolutionService =
                    new EntityResolutionService(
                            entityIndex,
                            new EntityResolver(new SimilarityDeduplicator()),
                            new FileResolutionDecisionStore(
                                    Path.of(
                                            file == null || file.isBlank()
                                                    ? "data/resolution-decisions.tsv"
                                                    : file)),
                            entityResolution);
            resolutionService.start(30);
        }
        List<ListProvider> providers = createProviders(config);
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(providers);

        // Initial ingestion on a background thread
        Thread.ofVirtual()
                .name("startup-ingest")
                .start(
                        () -> {
                            log.info("Starting initial sanctions list ingestion...");
                            try {
                                IngestionReport report = orchestrator.ingest(entityIndex);
                                log.info(
                                        "Ingestion complete [entities={}, duration={}ms]",
                                        report.totalEntitiesLoaded(),
                                        report.totalDuration().toMillis());
                            } catch (Exception e) {
                                log.error("Startup ingestion failed", e);
                            }
                        });

        // Set up Vert.x with optimized options
        VertxOptions vertxOptions =
                new VertxOptions()
                        .setPreferNativeTransport(true)
                        .setEventLoopPoolSize(Runtime.getRuntime().availableProcessors());
        Vertx vertx = Vertx.vertx(vertxOptions);

        // Build router
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create().setBodyLimit(1024 * (long) 1024));

        // Address normalizer (gracefully degrades if libpostal unavailable)
        AddressNormalizer addressNormalizer = new AddressNormalizer();
        addressNormalizer.init();
        AddressMatchService addressMatchService = new AddressMatchService(addressNormalizer);

        // Register handlers
        ScreeningAuditEmitter auditEmitter = ScreeningAuditEmitter.logging();
        ScreeningHandler screeningHandler =
                new ScreeningHandler(matchEngine, entityIndex, objectMapper, config, auditEmitter)
                        .withResolution(entityResolution);
        AddressScreeningHandler addressScreeningHandler =
                new AddressScreeningHandler(addressMatchService, entityIndex, objectMapper, config);
        HealthHandler healthHandler = new HealthHandler(entityIndex, objectMapper);
        ListHandler listHandler = new ListHandler(entityIndex, orchestrator, objectMapper);
        PublicFunctionHandler publicFunctionHandler =
                new PublicFunctionHandler(PublicFunctionCatalog.bundled(), objectMapper);
        RiskHandler riskHandler = new RiskHandler(matchEngine, entityIndex, objectMapper, config);

        router.post("/api/v1/screen").handler(screeningHandler::handle);
        router.post("/api/v1/screen/batch").handler(screeningHandler::handleBatch);
        router.post("/api/v1/screen/identifier").handler(screeningHandler::handleIdentifier);
        router.post("/api/v1/screen/address").handler(addressScreeningHandler::handle);
        router.post("/api/v1/risk/assess").handler(riskHandler::handle);
        router.get("/api/v1/health").handler(healthHandler::handle);
        router.get("/api/v1/lists").handler(listHandler::handleGetLists);
        router.get("/api/v1/lists/:source/entities").handler(listHandler::handleGetEntities);
        router.post("/api/v1/lists/refresh").handler(ctx -> listHandler.handleRefresh(ctx, vertx));
        router.get("/api/v1/pep/functions").handler(publicFunctionHandler::handleGetSummary);
        router.get("/api/v1/pep/functions/:jurisdiction")
                .handler(publicFunctionHandler::handleGetJurisdiction);

        // Start server
        HttpServerOptions serverOptions =
                new HttpServerOptions()
                        .setTcpFastOpen(true)
                        .setTcpNoDelay(true)
                        .setTcpQuickAck(true)
                        .setReusePort(true)
                        .setIdleTimeout(60)
                        .setCompressionSupported(false);

        HttpServer server = vertx.createHttpServer(serverOptions);
        server.requestHandler(router)
                .listen(config.port())
                .onSuccess(
                        s ->
                                log.info(
                                        "Sieve server started on port {} [event-loops={}, native-transport={}]",
                                        s.actualPort(),
                                        vertxOptions.getEventLoopPoolSize(),
                                        vertx.isNativeTransportEnabled()))
                .onFailure(err -> log.error("Failed to start server", err));
    }

    static ObjectMapper createObjectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .setDefaultPropertyInclusion(
                        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
    }

    /**
     * Creates the match engine. Evidence weights other than the standard ones are read from the
     * {@code SIEVE_EVIDENCE_WEIGHTS} environment variable, for example {@code name=strict,
     * dob-exact=0.5}.
     */
    private static boolean envFlag(String key, boolean fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value.strip());
    }

    private static MatchEngine createMatchEngine() {
        NormalizedNameCache nameCache = new NormalizedNameCache();
        NgramIndex ngramIndex = new NgramIndex();
        EvidenceWeights weights = EvidenceWeights.parse(System.getenv("SIEVE_EVIDENCE_WEIGHTS"));
        if (!weights.isStandard()) {
            log.info(
                    "Evidence weights configured [name={}, weights={}]",
                    weights.name(),
                    weights.values());
        }
        return new CompositeMatchEngine(
                List.of(
                        new ExactMatchEngine(nameCache, ngramIndex),
                        new FuzzyMatchEngine(nameCache, ngramIndex),
                        new PhoneticMatchEngine(nameCache, ngramIndex),
                        new TokenMatchEngine(nameCache, ngramIndex)),
                weights);
    }

    /**
     * The same list selection as the Spring server: every list, less the ones switched off by
     * {@code SIEVE_*_ENABLED} flags. The UA NSDC list loads only when its API key is set.
     */
    private static List<ListProvider> createProviders(ServerConfig config) {
        Map<ListSource, Boolean> enabled = new EnumMap<>(ListSource.class);
        enabled.put(ListSource.OFAC_SDN, config.ofacEnabled());
        enabled.put(ListSource.EU_CONSOLIDATED, config.euEnabled());
        enabled.put(ListSource.UN_CONSOLIDATED, config.unEnabled());
        enabled.put(ListSource.UK_HMT, config.ukEnabled());
        List<ListProvider> providers = ProviderRegistry.select(enabled, Map.of(), true);
        log.info("Registered {} providers total", providers.size());
        return providers;
    }
}
