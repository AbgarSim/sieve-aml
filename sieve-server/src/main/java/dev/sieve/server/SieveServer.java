package dev.sieve.server;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.sieve.address.AddressMatchService;
import dev.sieve.address.AddressNormalizer;
import dev.sieve.core.audit.ScreeningAuditEmitter;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.media.AdverseMediaSearch;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.resolution.FileResolutionDecisionStore;
import dev.sieve.ingest.AlertWebhook;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.IngestionReport;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.ProviderRegistry;
import dev.sieve.ingest.dataset.DataQuality;
import dev.sieve.ingest.dataset.DatasetApi;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.ingest.media.GdeltAdverseMediaSearch;
import dev.sieve.ingest.media.GdeltGkgFeed;
import dev.sieve.ingest.pep.PublicFunctionCatalog;
import dev.sieve.ingest.ukpsc.CompaniesHouseOwnerLookup;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.EvidenceWeights;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.match.PhoneticMatchEngine;
import dev.sieve.match.TokenMatchEngine;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.media.NewsMentionIndex;
import dev.sieve.match.resolution.EntityResolutionService;
import dev.sieve.match.resolution.EntityResolver;
import dev.sieve.server.handler.AddressScreeningHandler;
import dev.sieve.server.handler.AdverseMediaHandler;
import dev.sieve.server.handler.AuditHandler;
import dev.sieve.server.handler.DatasetHandler;
import dev.sieve.server.handler.DecisionHandler;
import dev.sieve.server.handler.HealthHandler;
import dev.sieve.server.handler.ListHandler;
import dev.sieve.server.handler.MonitoringHandler;
import dev.sieve.server.handler.OnboardingHandler;
import dev.sieve.server.handler.PublicFunctionHandler;
import dev.sieve.server.handler.QualityHandler;
import dev.sieve.server.handler.ResolutionHandler;
import dev.sieve.server.handler.RiskHandler;
import dev.sieve.server.handler.ScreeningHandler;
import dev.sieve.server.handler.SubjectAccessHandler;
import dev.sieve.store.StoreDatabase;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.audit.ScreeningReplayer;
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.decision.AlertDecisions;
import dev.sieve.store.monitoring.MonitoringStore;
import dev.sieve.store.monitoring.MonitoringWebhook;
import dev.sieve.store.monitoring.PortfolioMonitor;
import dev.sieve.store.onboarding.OnboardingApi;
import dev.sieve.store.onboarding.OnboardingCaseStore;
import dev.sieve.store.quality.QualityChecker;
import dev.sieve.store.quality.QualityStore;
import dev.sieve.store.revision.EntityRevisionStore;
import dev.sieve.store.subjectaccess.SubjectAccess;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.ext.web.handler.CorsHandler;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
        EntityResolutionService resolutionService = null;
        if (envFlag("SIEVE_RESOLUTION_ENABLED", true)) {
            matchEngine = new DeduplicatingMatchEngine(matchEngine, entityResolution);
            String file = System.getenv("SIEVE_RESOLUTION_DECISIONS");
            resolutionService =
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
        IngestionOrchestrator orchestrator = operations(new IngestionOrchestrator(providers));

        // Optional PostgreSQL: the audit trail and the other compliance records
        StoreDatabase database = database();
        // Keep the records of every dataset version so past screenings can be re-run
        EntityRevisionStore revisions =
                database == null
                        ? null
                        : new EntityRevisionStore(
                                database.jdbc(), database.transactions(), objectMapper);
        if (revisions != null) {
            orchestrator.onDatasetVersion(revisions::recordOrSeed);
        }
        // Data quality checks on every new dataset version, kept in the database
        QualityStore qualityStore =
                database == null ? null : new QualityStore(database.jdbc(), objectMapper);
        QualityChecker qualityChecker =
                qualityStore == null
                        ? null
                        : new QualityChecker(
                                new DataQuality(
                                        new DataQuality.Limits(
                                                envDouble("SIEVE_QUALITY_UNUSABLE_NAME", 0.01),
                                                envDouble("SIEVE_QUALITY_BAD_BIRTH_DATE", 0.01),
                                                envDouble(
                                                        "SIEVE_QUALITY_UNRESOLVED_COUNTRY", 0.05)),
                                        CountryNormalizer.standard(),
                                        Clock.systemUTC()),
                                qualityStore,
                                orchestrator);
        if (qualityChecker != null) {
            orchestrator.onDatasetVersion(qualityChecker::onDatasetVersion);
        }

        // Each list's refresh schedule, read up front so a bad expression stops the start
        var refreshSchedules =
                ListRefreshSchedule.schedules(orchestrator.sources(), System::getenv);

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
                                // No new version when the lists did not change since the last
                                // start: history and quality reports still begin somewhere
                                long version =
                                        orchestrator
                                                .datasetVersions()
                                                .flatMap(DatasetVersions::current)
                                                .map(DatasetVersion::number)
                                                .orElse(0L);
                                if (revisions != null) {
                                    revisions.seedIfEmpty(entityIndex.all(), version);
                                }
                                if (qualityChecker != null) {
                                    qualityChecker.checkAllIfEmpty(version, entityIndex);
                                }
                            } catch (Exception e) {
                                log.error("Startup ingestion failed", e);
                            }
                        });

        ListRefreshSchedule.start(orchestrator, entityIndex, refreshSchedules);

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
        AuditTrail auditTrail = null;
        AuditRecorder auditRecorder = null;
        AlertDecisionStore decisionStore = null;
        AlertDecisions alertDecisions = null;
        ScreeningReplayer replayer = null;
        MonitoringStore monitoringStore = null;
        PortfolioMonitor monitor = null;
        String monitoringWebhook = System.getenv("SIEVE_MONITORING_WEBHOOK_URL");
        if (database != null) {
            auditTrail = new AuditTrail(database.jdbc(), database.transactions());
            auditRecorder =
                    new AuditRecorder(
                            auditTrail,
                            entityIndex,
                            matchEngine,
                            objectMapper,
                            SieveServer.class.getPackage().getImplementationVersion(),
                            orchestrator.datasetVersions().orElse(null));
            scheduleAuditRetention(auditTrail);
            String resolutionFile = System.getenv("SIEVE_RESOLUTION_DECISIONS");
            ObjectMapper requests = objectMapper;
            replayer =
                    new ScreeningReplayer(
                            revisions,
                            (request, threshold) ->
                                    ScreeningHandler.nameRequest(
                                            requests.readValue(
                                                    request,
                                                    new TypeReference<Map<String, Object>>() {}),
                                            threshold),
                            SieveServer::createMatchEngine,
                            resolutionFile == null || resolutionFile.isBlank()
                                    ? null
                                    : Path.of(resolutionFile),
                            config.maxResults(),
                            onboardingMaxHits(),
                            auditRecorder,
                            objectMapper,
                            addressMatchService);
            decisionStore = new AlertDecisionStore(database.jdbc());
            alertDecisions =
                    new AlertDecisions(
                            decisionStore,
                            auditTrail,
                            auditRecorder,
                            entityIndex,
                            System.getenv("SIEVE_SECOND_REVIEW"),
                            objectMapper);
            monitoringStore =
                    new MonitoringStore(database.jdbc(), database.transactions(), objectMapper);
            double defaultThreshold = config.defaultThreshold();
            monitor =
                    new PortfolioMonitor(
                            monitoringStore,
                            matchEngine,
                            entityIndex,
                            request ->
                                    ScreeningHandler.nameRequest(
                                            request,
                                            request.get("threshold") instanceof Number n
                                                    ? n.doubleValue()
                                                    : defaultThreshold),
                            config.maxResults(),
                            envFlag("SIEVE_MONITORING_ENABLED", true),
                            auditRecorder,
                            orchestrator,
                            monitoringWebhook == null || monitoringWebhook.isBlank()
                                    ? null
                                    : new MonitoringWebhook(
                                            URI.create(monitoringWebhook.strip()), objectMapper),
                            alertDecisions);
            orchestrator.onDatasetVersion(monitor::onDatasetVersion);
        }
        ScreeningHandler screeningHandler =
                new ScreeningHandler(matchEngine, entityIndex, objectMapper, config, auditEmitter)
                        .withResolution(entityResolution)
                        .withAudit(auditRecorder)
                        .withDecisions(alertDecisions);
        AuditHandler auditHandler =
                new AuditHandler(
                                Optional.ofNullable(auditTrail),
                                System.getenv("SIEVE_AUDIT_TOKEN"),
                                objectMapper)
                        .withReplay(replayer);
        DecisionHandler decisionHandler =
                new DecisionHandler(
                        Optional.ofNullable(alertDecisions),
                        Optional.ofNullable(decisionStore),
                        System.getenv("SIEVE_AUDIT_TOKEN"),
                        objectMapper);
        SubjectAccessHandler subjectAccessHandler =
                new SubjectAccessHandler(
                        database == null
                                ? Optional.empty()
                                : Optional.of(
                                        new SubjectAccess(
                                                auditTrail,
                                                decisionStore,
                                                monitoringStore,
                                                auditRecorder,
                                                objectMapper,
                                                (int) envDouble("SIEVE_AUDIT_RETENTION_DAYS", 0),
                                                Clock.systemUTC())),
                        System.getenv("SIEVE_AUDIT_TOKEN"),
                        objectMapper);
        String caseFile = System.getenv("SIEVE_ONBOARDING_CASE_FILE");
        OnboardingHandler onboardingHandler =
                new OnboardingHandler(
                        new OnboardingApi(
                                matchEngine,
                                entityIndex,
                                config.defaultThreshold(),
                                onboardingMaxHits(),
                                new OnboardingCaseStore(
                                        caseFile == null ? "data/onboarding-cases.jsonl" : caseFile,
                                        objectMapper),
                                auditRecorder,
                                CompaniesHouseOwnerLookup.fromEnvironment()
                                        .<OnboardingApi.OwnerSource>map(lookup -> lookup::owners)
                                        .orElse(null)),
                        objectMapper);
        QualityHandler qualityHandler =
                new QualityHandler(Optional.ofNullable(qualityStore), objectMapper);
        MonitoringHandler monitoringHandler =
                new MonitoringHandler(
                        Optional.ofNullable(monitor),
                        Optional.ofNullable(monitoringStore),
                        monitoringWebhook != null && !monitoringWebhook.isBlank(),
                        System.getenv("SIEVE_AUDIT_TOKEN"),
                        objectMapper);
        AddressScreeningHandler addressScreeningHandler =
                new AddressScreeningHandler(addressMatchService, entityIndex, objectMapper, config);
        HealthHandler healthHandler = new HealthHandler(entityIndex, objectMapper);
        ListHandler listHandler = new ListHandler(entityIndex, orchestrator, objectMapper);
        PublicFunctionHandler publicFunctionHandler =
                new PublicFunctionHandler(PublicFunctionCatalog.bundled(), objectMapper);
        RiskHandler riskHandler = new RiskHandler(matchEngine, entityIndex, objectMapper, config);
        ResolutionHandler resolutionHandler =
                new ResolutionHandler(
                        Optional.ofNullable(resolutionService), entityIndex, objectMapper);
        AdverseMediaHandler adverseMediaHandler =
                new AdverseMediaHandler(
                        adverseMedia(),
                        (int) envDouble("SIEVE_ADVERSE_MEDIA_LOOKBACK_DAYS", 90),
                        (int) envDouble("SIEVE_ADVERSE_MEDIA_MAX_ARTICLES", 25),
                        objectMapper);
        DatasetHandler datasetHandler =
                new DatasetHandler(new DatasetApi(orchestrator), objectMapper);

        // Pages allowed to call the onboarding scan from a browser
        String origins = System.getenv("SIEVE_ONBOARDING_ALLOWED_ORIGINS");
        List<String> allowed =
                java.util.Arrays.stream(
                                (origins == null ? "https://sieveaml.org" : origins).split(","))
                        .map(String::strip)
                        .filter(o -> !o.isEmpty())
                        .toList();
        if (!allowed.isEmpty()) {
            router.route("/api/v1/onboarding/*")
                    .handler(
                            CorsHandler.create()
                                    .addOrigins(allowed)
                                    .allowedMethods(Set.of(HttpMethod.GET, HttpMethod.POST))
                                    .allowedHeader("Content-Type"));
        }
        router.post("/api/v1/onboarding/screen").handler(onboardingHandler::handleScreen);
        router.get("/api/v1/onboarding/cases/:caseId").handler(onboardingHandler::handleCase);
        router.post("/api/v1/screen").handler(screeningHandler::handle);
        router.post("/api/v1/screen/batch").handler(screeningHandler::handleBatch);
        router.post("/api/v1/screen/identifier").handler(screeningHandler::handleIdentifier);
        router.post("/api/v1/screen/wallet").handler(screeningHandler::handleWallet);
        router.post("/api/v1/screen/address").handler(addressScreeningHandler::handle);
        router.post("/api/v1/risk/assess").handler(riskHandler::handle);
        router.get("/api/v1/health").handler(healthHandler::handle);
        router.get("/api/v1/lists").handler(listHandler::handleGetLists);
        router.get("/api/v1/lists/:source/entities").handler(listHandler::handleGetEntities);
        router.post("/api/v1/lists/refresh").handler(ctx -> listHandler.handleRefresh(ctx, vertx));
        router.get("/api/v1/resolution/entities/:id").handler(resolutionHandler::handleEntity);
        router.get("/api/v1/resolution/decisions").handler(resolutionHandler::handleDecisions);
        router.post("/api/v1/resolution/decisions").handler(resolutionHandler::handleDecide);
        router.delete("/api/v1/resolution/decisions/:id")
                .handler(resolutionHandler::handleWithdraw);
        router.post("/api/v1/adverse-media").handler(adverseMediaHandler::handle);
        router.get("/api/v1/audit").handler(auditHandler::handleList);
        router.get("/api/v1/audit/export").handler(auditHandler::handleExport);
        router.get("/api/v1/audit/verify").handler(auditHandler::handleVerify);
        router.get("/api/v1/audit/:id").handler(auditHandler::handleGet);
        router.post("/api/v1/audit/:id/replay").handler(auditHandler::handleReplay);
        router.get("/api/v1/monitoring/customers").handler(monitoringHandler::handleList);
        router.put("/api/v1/monitoring/customers/:reference").handler(monitoringHandler::handlePut);
        router.get("/api/v1/monitoring/customers/:reference").handler(monitoringHandler::handleGet);
        router.delete("/api/v1/monitoring/customers/:reference")
                .handler(monitoringHandler::handleDelete);
        router.get("/api/v1/monitoring/events").handler(monitoringHandler::handleEvents);
        router.post("/api/v1/monitoring/run").handler(monitoringHandler::handleRun);
        router.get("/api/v1/monitoring/status").handler(monitoringHandler::handleStatus);
        router.post("/api/v1/decisions").handler(decisionHandler::handleDecide);
        router.get("/api/v1/decisions").handler(decisionHandler::handleList);
        router.get("/api/v1/decisions/:id").handler(decisionHandler::handleGet);
        router.post("/api/v1/decisions/:id/review").handler(decisionHandler::handleReview);
        router.post("/api/v1/subject-access/items").handler(subjectAccessHandler::handleItems);
        router.post("/api/v1/subject-access/report").handler(subjectAccessHandler::handleReport);
        router.get("/api/v1/datasets").handler(datasetHandler::handleDatasets);
        router.get("/api/v1/datasets/:number").handler(datasetHandler::handleDataset);
        router.get("/api/v1/datasets/:number/quality").handler(qualityHandler::handleVersion);
        router.get("/api/v1/quality").handler(qualityHandler::handleLatest);
        router.get("/api/v1/changes").handler(datasetHandler::handleChanges);
        router.get("/api/v1/alerts").handler(datasetHandler::handleAlerts);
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

    /**
     * The JSON settings every Vert.x response uses: ISO dates, null fields left out.
     *
     * @return a configured mapper
     */
    public static ObjectMapper createObjectMapper() {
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
    /**
     * The same list health and dataset version settings as the Spring server, read from the
     * environment: {@code SIEVE_DATASETS_FILE} (default {@code data/dataset-versions.jsonl}, empty
     * keeps versions in memory only), {@code SIEVE_ALERTS_MAX_DROP_SHARE} (0.5), {@code
     * SIEVE_ALERTS_MIN_RECORDS} (20) and {@code SIEVE_ALERTS_WEBHOOK_URL}.
     */
    static IngestionOrchestrator operations(IngestionOrchestrator orchestrator) {
        orchestrator.withDropGuard(
                envDouble("SIEVE_ALERTS_MAX_DROP_SHARE", 0.5),
                (int) envDouble("SIEVE_ALERTS_MIN_RECORDS", 20));
        String webhook = System.getenv("SIEVE_ALERTS_WEBHOOK_URL");
        if (webhook != null && !webhook.isBlank()) {
            URI url = URI.create(webhook.strip());
            orchestrator.onAlert(new AlertWebhook(url));
            log.info("List alerts go to a webhook [host={}]", url.getHost());
        }
        String file = System.getenv("SIEVE_DATASETS_FILE");
        if (file == null) {
            file = "data/dataset-versions.jsonl";
        }
        orchestrator.withDatasetVersions(
                new DatasetVersions(file.isBlank() ? null : Path.of(file.strip())));
        return orchestrator;
    }

    /**
     * The adverse media index, as the Spring server builds it: off unless {@code
     * SIEVE_ADVERSE_MEDIA_ENABLED=true}; {@code SIEVE_ADVERSE_MEDIA_INDEX} is {@code gkg} (local
     * window of GDELT news files, refreshed every 15 minutes) or {@code doc-api} (GDELT search
     * API).
     */
    static Optional<AdverseMediaSearch> adverseMedia() {
        if (!envFlag("SIEVE_ADVERSE_MEDIA_ENABLED", false)) {
            return Optional.empty();
        }
        String index = System.getenv("SIEVE_ADVERSE_MEDIA_INDEX");
        index = index == null || index.isBlank() ? "gkg" : index.strip().toLowerCase(Locale.ROOT);
        switch (index) {
            case "doc-api" -> {
                log.info("Adverse media on, asking the GDELT search API per name");
                return Optional.of(new GdeltAdverseMediaSearch());
            }
            case "gkg" -> {
                NewsMentionIndex news =
                        new NewsMentionIndex(
                                new GdeltGkgFeed(
                                        envFlag("SIEVE_ADVERSE_MEDIA_INCLUDE_TRANSLATED", true)),
                                "GDELT GKG",
                                Duration.ofHours(
                                        (long) envDouble("SIEVE_ADVERSE_MEDIA_BACKFILL_HOURS", 6)),
                                Duration.ofHours(
                                        (long)
                                                envDouble(
                                                        "SIEVE_ADVERSE_MEDIA_RETENTION_HOURS", 72)),
                                envDouble("SIEVE_ADVERSE_MEDIA_NAME_THRESHOLD", 0.92),
                                Clock.systemUTC());
                Executors.newSingleThreadScheduledExecutor(
                                Thread.ofPlatform()
                                        .name("adverse-media-refresh")
                                        .daemon()
                                        .factory())
                        .scheduleWithFixedDelay(
                                () -> {
                                    try {
                                        news.refresh();
                                    } catch (RuntimeException e) {
                                        log.error("Adverse media refresh failed", e);
                                    }
                                },
                                0,
                                15,
                                TimeUnit.MINUTES);
                log.info("Adverse media on, reading GDELT news files");
                return Optional.of(news);
            }
            default ->
                    throw new IllegalArgumentException(
                            "SIEVE_ADVERSE_MEDIA_INDEX must be gkg or doc-api, not " + index);
        }
    }

    /**
     * Connects to PostgreSQL when {@code SIEVE_DATABASE_URL} is set (with {@code
     * SIEVE_DATABASE_USER} and {@code SIEVE_DATABASE_PASSWORD}) and migrates the schema, the same
     * schema the Spring server uses. Without it the server stays in memory and keeps no audit
     * trail.
     */
    static StoreDatabase database() {
        String url = System.getenv("SIEVE_DATABASE_URL");
        if (url == null || url.isBlank()) {
            log.info("No database configured (SIEVE_DATABASE_URL); audit trail off");
            return null;
        }
        return StoreDatabase.connect(
                url.strip(),
                System.getenv("SIEVE_DATABASE_USER"),
                System.getenv("SIEVE_DATABASE_PASSWORD"));
    }

    /**
     * Removes audit records older than {@code SIEVE_AUDIT_RETENTION_DAYS} once a day; 0 or unset
     * keeps them for ever, as on the Spring server.
     */
    private static void scheduleAuditRetention(AuditTrail trail) {
        int days = (int) envDouble("SIEVE_AUDIT_RETENTION_DAYS", 0);
        if (days <= 0) {
            return;
        }
        Executors.newSingleThreadScheduledExecutor(
                        Thread.ofPlatform().name("audit-retention").daemon().factory())
                .scheduleWithFixedDelay(
                        () -> {
                            try {
                                Instant cutoff = Instant.now().minus(Duration.ofDays(days));
                                long removed = trail.purgeRecordedBefore(cutoff);
                                if (removed > 0) {
                                    log.info(
                                            "Audit records past retention removed [count={},"
                                                    + " before={}]",
                                            removed,
                                            cutoff);
                                }
                            } catch (RuntimeException e) {
                                log.error("Audit retention purge failed", e);
                            }
                        },
                        1,
                        24 * 60,
                        TimeUnit.MINUTES);
    }

    /** The most hits an onboarding scan shows per party: {@code SIEVE_ONBOARDING_MAX_HITS}. */
    private static int onboardingMaxHits() {
        return (int) Math.max(1, Math.min(100, envDouble("SIEVE_ONBOARDING_MAX_HITS", 10)));
    }

    private static double envDouble(String key, double fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : Double.parseDouble(value.strip());
    }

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
