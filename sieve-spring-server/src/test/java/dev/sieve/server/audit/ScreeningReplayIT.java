package dev.sieve.server.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.dataset.DatasetVersion;
import dev.sieve.ingest.dataset.DatasetVersions;
import dev.sieve.match.EvidenceWeights;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.server.persistence.EntityRevisionStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rebuilds past dataset versions from record revisions and re-runs stored screenings against them,
 * on a real PostgreSQL database. Set {@code SIEVE_TEST_DB_URL} to run it; CI provides one.
 */
class ScreeningReplayIT {

    private EntityRevisionStore revisions;
    private ObjectMapper json;
    private ScreeningReplayer replayer;
    private ScreeningAuditRecorder recorder;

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
        json = new ObjectMapper().findAndRegisterModules();
        revisions =
                new EntityRevisionStore(
                        new JdbcTemplate(dataSource),
                        new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                        json);
        SieveProperties properties = mock(SieveProperties.class);
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.8, 50, null, null));
        recorder = mock(ScreeningAuditRecorder.class);
        when(recorder.algorithmVersion()).thenReturn("sieve dev CompositeMatchEngine");
        replayer =
                new ScreeningReplayer(revisions, new ScreeningMapper(), properties, recorder, json);
    }

    private static SanctionedEntity person(String id, String name) {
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

    /** Screens like the server and stores the record the server would have stored. */
    private AuditRecord screen(String name, EntityIndex index, DatasetVersion version)
            throws Exception {
        ScreeningRequestDto dto = new ScreeningRequestDto(name, null, null, null);
        List<MatchResult> results =
                SieveConfiguration.compositeEngine(EvidenceWeights.standard())
                        .screen(new ScreeningMapper().toDomain(dto, 0.8), index);
        AuditEntry entry =
                new AuditEntry(
                        UUID.randomUUID(),
                        Instant.now(),
                        "NAME",
                        null,
                        null,
                        null,
                        name,
                        results.isEmpty() ? "NO_MATCH" : "MATCH",
                        results.size(),
                        null,
                        0.8,
                        "sieve dev CompositeMatchEngine",
                        version.label(),
                        1,
                        json.writeValueAsString(dto),
                        json.writeValueAsString(ScreeningAuditRecorder.hits(results)),
                        "{}");
        return AuditRecord.seal(1, entry, AuditRecord.GENESIS_HASH);
    }

    @Test
    void shouldRebuildEachVersionAndReproduceItsScreening() throws Exception {
        EntityIndex index = new InMemoryEntityIndex();
        DatasetVersions versions = new DatasetVersions(null);
        versions.baseline(index);

        index.replaceSource(
                ListSource.OFAC_SDN,
                List.of(person("A", "Ivan Petrov"), person("B", "Olga Sokolova")));
        DatasetVersion v1 = versions.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();
        revisions.record(v1, index);
        AuditRecord before = screen("Ivan Petrov", index, v1);

        // Version 2: A renamed, B removed, C added.
        index.replaceSource(
                ListSource.OFAC_SDN,
                List.of(person("A", "Zebulon Quartermaine"), person("C", "Ivan Petrof")));
        DatasetVersion v2 = versions.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();
        revisions.record(v2, index);
        AuditRecord after = screen("Ivan Petrov", index, v2);

        List<String> atV1 = new ArrayList<>();
        revisions.forEachAt(1, e -> atV1.add(e.id() + "=" + e.primaryName().fullName()));
        assertThat(atV1).containsExactlyInAnyOrder("A=Ivan Petrov", "B=Olga Sokolova");

        ScreeningReplayer.Replay r1 = replayer.replay(before);
        assertThat(r1.replayed()).isTrue();
        assertThat(r1.datasetReproduced()).isTrue();
        assertThat(r1.records()).isEqualTo(2);
        assertThat(r1.sameResults()).isTrue();
        assertThat(r1.results()).extracting(h -> h.get("entityId")).contains("A");

        ScreeningReplayer.Replay r2 = replayer.replay(after);
        assertThat(r2.datasetReproduced()).isTrue();
        assertThat(r2.sameResults()).isTrue();
        assertThat(r2.results()).extracting(h -> h.get("entityId")).doesNotContain("A");
    }

    @Test
    void shouldSeedFromLoadedRecordsAndRefuseOlderVersions() throws Exception {
        EntityIndex index = new InMemoryEntityIndex();
        index.replaceSource(ListSource.OFAC_SDN, List.of(person("A", "Ivan Petrov")));
        assertThat(revisions.seedIfEmpty(index.all(), 5)).isEqualTo(1);
        assertThat(revisions.seedIfEmpty(index.all(), 6)).isZero();
        assertThat(revisions.earliestVersion()).contains(5L);

        DatasetVersion old =
                new DatasetVersion(3, Instant.now(), 1, "0000000000000000", java.util.Map.of());
        ScreeningReplayer.Replay r = replayer.replay(screen("Ivan Petrov", index, old));

        assertThat(r.replayed()).isFalse();
        assertThat(r.reason()).contains("not kept").contains("v5");
    }

    @Test
    void shouldReportDifferencesWhenTheStoredResultsDoNotMatch() throws Exception {
        EntityIndex index = new InMemoryEntityIndex();
        DatasetVersions versions = new DatasetVersions(null);
        versions.baseline(index);
        index.replaceSource(ListSource.OFAC_SDN, List.of(person("A", "Ivan Petrov")));
        DatasetVersion v1 = versions.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();
        revisions.record(v1, index);
        AuditRecord real = screen("Ivan Petrov", index, v1);
        AuditEntry e = real.entry();
        AuditEntry altered =
                new AuditEntry(
                        e.id(),
                        e.recordedAt(),
                        e.kind(),
                        e.batchId(),
                        e.actor(),
                        e.reference(),
                        e.query(),
                        e.outcome(),
                        e.matchCount(),
                        e.topScore(),
                        e.threshold(),
                        e.algorithmVersion(),
                        e.datasetVersion(),
                        e.durationMs(),
                        e.request(),
                        "[]",
                        e.dataset());

        ScreeningReplayer.Replay r =
                replayer.replay(AuditRecord.seal(1, altered, AuditRecord.GENESIS_HASH));

        assertThat(r.sameResults()).isFalse();
        assertThat(r.differences())
                .singleElement()
                .satisfies(
                        d -> {
                            assertThat(d.get("entityId")).isEqualTo("A");
                            assertThat(d.get("scoreThen")).isNull();
                        });
    }
}
