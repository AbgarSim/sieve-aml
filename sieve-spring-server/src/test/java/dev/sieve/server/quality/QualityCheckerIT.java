package dev.sieve.server.quality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.IngestionAlert;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.dataset.DataQuality;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.QualityReport;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Runs and stores quality reports on a real PostgreSQL database. Set {@code SIEVE_TEST_DB_URL} to
 * run it; CI provides one.
 */
class QualityCheckerIT {

    private QualityStore store;
    private QualityChecker checker;
    private InMemoryEntityIndex index;
    private final List<IngestionAlert> alerts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        String url = System.getenv("SIEVE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "SIEVE_TEST_DB_URL is not set");
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(
                        url,
                        System.getenv().getOrDefault("SIEVE_TEST_DB_USER", "sieve"),
                        System.getenv().getOrDefault("SIEVE_TEST_DB_PASSWORD", "sieve"));
        Flyway.configure().dataSource(dataSource).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(dataSource).load().migrate();
        store =
                new QualityStore(
                        new JdbcTemplate(dataSource), new ObjectMapper().findAndRegisterModules());
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(provider()));
        orchestrator.onAlert(alerts::add);
        checker = new QualityChecker(new DataQuality(), store, orchestrator);
        index = new InMemoryEntityIndex();
    }

    private static ListProvider provider() {
        ListProvider provider = mock(ListProvider.class);
        when(provider.source()).thenReturn(ListSource.OFAC_SDN);
        return provider;
    }

    private static SanctionedEntity person(
            ListSource source, String id, String name, String country) {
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
                country == null ? null : List.of(country),
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH);
    }

    private static DatasetVersion version(long n, ListSource... changed) {
        Map<ListSource, DatasetVersion.SourceChange> sources =
                new java.util.EnumMap<>(ListSource.class);
        for (ListSource s : changed) {
            sources.put(s, new DatasetVersion.SourceChange(1, List.of("1"), List.of(), List.of()));
        }
        return new DatasetVersion(n, Instant.now(), 1, "0000000000000000", sources);
    }

    @Test
    void shouldStoreAReportPerChangedListAndAlertOnFailures() {
        index.add(person(ListSource.OFAC_SDN, "1", "Ivan Petrov", "Russia"));
        index.add(person(ListSource.UN_CONSOLIDATED, "2", "18", "Atlantis"));

        assertThat(checker.checkAllIfEmpty(1, index)).hasSize(2);
        assertThat(checker.checkAllIfEmpty(1, index)).isEmpty();
        assertThat(alerts)
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.source()).isEqualTo(ListSource.UN_CONSOLIDATED);
                            assertThat(a.kind()).isEqualTo(IngestionAlert.Kind.QUALITY_FAILED);
                            assertThat(a.message())
                                    .contains("unusable-name 1/1", "unresolved-country");
                        });

        // v2 changes only OFAC.
        checker.onDatasetVersion(version(2, ListSource.OFAC_SDN), index);
        assertThat(store.forVersion(2))
                .extracting(QualityReport::source)
                .containsExactly(ListSource.OFAC_SDN);

        List<QualityReport> latest = store.latest();
        assertThat(latest)
                .extracting(QualityReport::source, QualityReport::version, QualityReport::passed)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(ListSource.OFAC_SDN, 2L, true),
                        org.assertj.core.groups.Tuple.tuple(ListSource.UN_CONSOLIDATED, 1L, false));
        QualityReport un = latest.stream().filter(r -> !r.passed()).findFirst().orElseThrow();
        assertThat(un.failed())
                .extracting(QualityReport.Check::name)
                .containsExactly("unusable-name", "unresolved-country");
        assertThat(un.failed().get(1).examples()).containsExactly("Atlantis");
        assertThat(un.completeness()).containsEntry("country", 1.0);
    }
}
