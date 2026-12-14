package dev.sieve.server.config;

import dev.sieve.address.AddressMatchService;
import dev.sieve.address.AddressNormalizer;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.resolution.FileResolutionDecisionStore;
import dev.sieve.core.resolution.ResolutionDecisionStore;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.ingest.eu.EuConsolidatedProvider;
import dev.sieve.ingest.ofac.OfacSdnProvider;
import dev.sieve.ingest.pep.PublicFunctionCatalog;
import dev.sieve.ingest.uk.UkHmtProvider;
import dev.sieve.ingest.un.UnConsolidatedProvider;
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
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Central Spring configuration for the Sieve server.
 *
 * <p>Wires up the entity index, list providers, match engines, and ingestion orchestrator based on
 * the {@link SieveProperties} configuration.
 */
@Configuration
@EnableConfigurationProperties(SieveProperties.class)
public class SieveConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SieveConfiguration.class);

    /**
     * Creates the libpostal-backed address normalizer.
     *
     * <p>Only active when {@code sieve.address.libpostal-enabled=true}. Uses the Senzing libpostal
     * data model v1.2.0 for improved parsing accuracy when available.
     *
     * @param dataDir the libpostal data directory path
     * @return the address normalizer
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "sieve.address.libpostal-enabled", havingValue = "true")
    public AddressNormalizer addressNormalizer(
            @Value("${sieve.address.libpostal-data-dir:#{null}}") String dataDir) {
        AddressNormalizer normalizer = new AddressNormalizer(dataDir);
        normalizer.init();
        return normalizer;
    }

    /**
     * Creates the address normalizer used when libpostal is off. It falls back to simple
     * normalization, as the Vert.x server does, so address screening still works and the server
     * starts without libpostal.
     *
     * @return the address normalizer
     */
    @Bean(name = "addressNormalizer", destroyMethod = "shutdown")
    @ConditionalOnProperty(
            name = "sieve.address.libpostal-enabled",
            havingValue = "false",
            matchIfMissing = true)
    public AddressNormalizer fallbackAddressNormalizer() {
        AddressNormalizer normalizer = new AddressNormalizer();
        normalizer.init();
        return normalizer;
    }

    /**
     * Creates and registers all enabled list providers.
     *
     * @param properties the Sieve configuration properties
     * @return the list of enabled providers
     */
    @Bean
    public List<ListProvider> listProviders(SieveProperties properties) {
        List<ListProvider> providers = new ArrayList<>();

        SieveProperties.ListProperties ofacConfig = properties.lists().get("ofac-sdn");
        if (ofacConfig != null && ofacConfig.enabled()) {
            URI uri =
                    ofacConfig.url() != null
                            ? URI.create(ofacConfig.url())
                            : URI.create(
                                    "https://sanctionslistservice.ofac.treas.gov/api/PublicationPreview/exports/SDN.XML");
            providers.add(new OfacSdnProvider(uri));
            log.info("Registered OFAC SDN provider [url={}]", uri);
        }

        SieveProperties.ListProperties ukHmtConfig = properties.lists().get("uk-hmt");
        if (ukHmtConfig != null && ukHmtConfig.enabled()) {
            URI ukUri =
                    ukHmtConfig.url() != null
                            ? URI.create(ukHmtConfig.url())
                            : URI.create(
                                    "https://sanctionslist.fcdo.gov.uk/docs/UK-Sanctions-List.xml");
            providers.add(new UkHmtProvider(ukUri));
            log.info("Registered UK HMT provider [url={}]", ukUri);
        }

        SieveProperties.ListProperties euConfig = properties.lists().get("eu-consolidated");
        if (euConfig != null && euConfig.enabled()) {
            URI euUri =
                    euConfig.url() != null
                            ? URI.create(euConfig.url())
                            : URI.create(
                                    "https://webgate.ec.europa.eu/fsd/fsf/public/files/xmlFullSanctionsList_1_1/content?token=dG9rZW4tMjAxNw");
            providers.add(new EuConsolidatedProvider(euUri));
            log.info("Registered EU Consolidated provider [url={}]", euUri);
        }

        SieveProperties.ListProperties unConfig = properties.lists().get("un-consolidated");
        if (unConfig != null && unConfig.enabled()) {
            URI unUri =
                    unConfig.url() != null
                            ? URI.create(unConfig.url())
                            : URI.create(
                                    "https://scsanctions.un.org/resources/xml/en/consolidated.xml");
            providers.add(new UnConsolidatedProvider(unUri));
            log.info("Registered UN Consolidated provider [url={}]", unUri);
        }

        if (providers.isEmpty()) {
            log.warn("No list providers are enabled — the index will remain empty");
        }

        return providers;
    }

    /**
     * Creates the composite match engine combining exact and fuzzy matching.
     *
     * @return the composite match engine
     */
    /**
     * The EU list of prominent public functions the ingest module ships, which the PEP endpoints
     * serve.
     *
     * @return the bundled catalogue
     */
    @Bean
    public PublicFunctionCatalog publicFunctionCatalog() {
        return PublicFunctionCatalog.bundled();
    }

    /**
     * Resolved entities across lists, filled in the background by {@link #entityResolutionService}.
     *
     * @return the resolution index
     */
    @Bean
    public DeduplicationIndex entityResolution() {
        return new DeduplicationIndex();
    }

    /**
     * Keeps entity resolution current: resolves again after every refresh and every reviewer
     * decision.
     *
     * @param properties the configuration
     * @param entityIndex the loaded records
     * @param entityResolution where resolved entities are published
     * @return the running service
     */
    @Bean(destroyMethod = "close")
    public EntityResolutionService entityResolutionService(
            SieveProperties properties,
            EntityIndex entityIndex,
            DeduplicationIndex entityResolution) {
        SieveProperties.ResolutionProperties config = properties.resolution();
        String file = config.decisionsFile();
        ResolutionDecisionStore store =
                new FileResolutionDecisionStore(
                        file == null || file.isBlank() ? null : java.nio.file.Path.of(file));
        EntityResolutionService service =
                new EntityResolutionService(
                        entityIndex,
                        new EntityResolver(new SimilarityDeduplicator()),
                        store,
                        entityResolution);
        if (config.enabled()) {
            service.start(config.pollSeconds());
        }
        return service;
    }

    @Bean
    public MatchEngine matchEngine(
            SieveProperties properties, DeduplicationIndex entityResolution) {
        EvidenceWeights weights = properties.screening().evidenceWeights();
        if (!weights.isStandard()) {
            log.info(
                    "Evidence weights configured [name={}, weights={}]",
                    weights.name(),
                    weights.values());
        }
        CompositeMatchEngine engine = compositeEngine(weights);
        return properties.resolution().enabled()
                ? new DeduplicatingMatchEngine(engine, entityResolution)
                : engine;
    }

    /**
     * Builds the name match engine with its own name caches, so screening another index (such as a
     * past dataset version) does not disturb the caches of the live one.
     *
     * @param weights the evidence weights
     * @return a new engine
     */
    public static CompositeMatchEngine compositeEngine(EvidenceWeights weights) {
        NormalizedNameCache nameCache = new NormalizedNameCache();
        NgramIndex ngramIndex = new NgramIndex();
        return new CompositeMatchEngine(
                List.of(
                        new ExactMatchEngine(nameCache, ngramIndex),
                        new FuzzyMatchEngine(nameCache, ngramIndex),
                        new PhoneticMatchEngine(nameCache, ngramIndex),
                        new TokenMatchEngine(nameCache, ngramIndex)),
                weights);
    }

    /**
     * Creates the address match service for address-based screening.
     *
     * @param addressNormalizer the address normalizer (backed by libpostal)
     * @return the address match service
     */
    @Bean
    public AddressMatchService addressMatchService(AddressNormalizer addressNormalizer) {
        return new AddressMatchService(addressNormalizer);
    }

    /**
     * Creates the ingestion orchestrator from the registered providers.
     *
     * @param providers the list of enabled providers
     * @return the ingestion orchestrator
     */
    @Bean
    public IngestionOrchestrator ingestionOrchestrator(
            List<ListProvider> providers, SieveProperties properties) {
        return operations(plainOrchestrator(providers), properties);
    }

    /**
     * Adds the drop guard, alert webhook and dataset version log to an orchestrator.
     *
     * @param orchestrator the orchestrator
     * @param properties the configuration
     * @return the same orchestrator
     */
    static IngestionOrchestrator operations(
            IngestionOrchestrator orchestrator, SieveProperties properties) {
        SieveProperties.AlertProperties alerts = properties.alerts();
        if (alerts != null) {
            orchestrator.withDropGuard(alerts.maxDropShare(), alerts.minRecords());
            if (alerts.webhookUrl() != null && !alerts.webhookUrl().isBlank()) {
                orchestrator.onAlert(new AlertWebhook(URI.create(alerts.webhookUrl().strip())));
                log.info(
                        "List alerts go to a webhook [host={}]",
                        URI.create(alerts.webhookUrl().strip()).getHost());
            }
        }
        SieveProperties.PrivacyProperties privacy = properties.privacy();
        String removals = privacy == null ? null : privacy.removalsFile();
        if (removals != null && !removals.isBlank()) {
            try {
                dev.sieve.ingest.privacy.Removals own =
                        dev.sieve.ingest.privacy.Removals.load(
                                java.nio.file.Path.of(removals.strip()));
                orchestrator.withRemovals(dev.sieve.ingest.privacy.Removals.standard().plus(own));
                log.info("Own removals applied [file={}, records={}]", removals, own.size());
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Cannot read removals file " + removals, e);
            }
        }
        SieveProperties.DatasetProperties datasets = properties.datasets();
        String file = datasets == null ? null : datasets.file();
        orchestrator.withDatasetVersions(
                new DatasetVersions(
                        file == null || file.isBlank() ? null : java.nio.file.Path.of(file)));
        return orchestrator;
    }

    private IngestionOrchestrator plainOrchestrator(List<ListProvider> providers) {
        if (providers.isEmpty()) {
            log.warn("No providers registered — ingestion orchestrator will have no sources");
            return new IngestionOrchestrator(
                    List.of(new dev.sieve.ingest.eu.EuConsolidatedProvider()));
        }
        return new IngestionOrchestrator(providers);
    }
}
