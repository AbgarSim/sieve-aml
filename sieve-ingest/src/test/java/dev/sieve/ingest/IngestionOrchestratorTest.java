package dev.sieve.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Provenance;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IngestionOrchestratorTest {

    @Test
    void shouldIngestFromAllProviders() {
        ListProvider provider1 = mockProvider(ListSource.OFAC_SDN, 3);
        ListProvider provider2 = mockProvider(ListSource.EU_CONSOLIDATED, 2);

        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(provider1, provider2));
        EntityIndex index = new InMemoryEntityIndex();

        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.totalEntitiesLoaded()).isEqualTo(5);
        assertThat(report.results()).hasSize(2);
        assertThat(report.results().get(ListSource.OFAC_SDN).status())
                .isEqualTo(ProviderResult.Status.SUCCESS);
        assertThat(report.results().get(ListSource.EU_CONSOLIDATED).status())
                .isEqualTo(ProviderResult.Status.SUCCESS);
        assertThat(index.size()).isEqualTo(5);
    }

    @Test
    void shouldIngestSelectiveSources() {
        ListProvider provider1 = mockProvider(ListSource.OFAC_SDN, 3);
        ListProvider provider2 = mockProvider(ListSource.EU_CONSOLIDATED, 2);

        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(provider1, provider2));
        EntityIndex index = new InMemoryEntityIndex();

        IngestionReport report = orchestrator.ingest(index, Set.of(ListSource.OFAC_SDN));

        assertThat(report.totalEntitiesLoaded()).isEqualTo(3);
        assertThat(report.results().get(ListSource.OFAC_SDN).status())
                .isEqualTo(ProviderResult.Status.SUCCESS);
        assertThat(report.results().get(ListSource.EU_CONSOLIDATED).status())
                .isEqualTo(ProviderResult.Status.SKIPPED);
    }

    @Test
    void shouldHandleProviderFailure() {
        ListProvider failingProvider = mock(ListProvider.class);
        when(failingProvider.source()).thenReturn(ListSource.OFAC_SDN);
        when(failingProvider.fetch())
                .thenThrow(new ListIngestionException("Network error", ListSource.OFAC_SDN));

        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(failingProvider));
        EntityIndex index = new InMemoryEntityIndex();

        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.totalEntitiesLoaded()).isZero();
        assertThat(report.results().get(ListSource.OFAC_SDN).status())
                .isEqualTo(ProviderResult.Status.FAILED);
        assertThat(report.results().get(ListSource.OFAC_SDN).error()).isPresent();
    }

    @Test
    void shouldReportFailedStatusWhenLastFetchFailed() throws Exception {
        ListProvider failingProvider = mock(ListProvider.class);
        when(failingProvider.source()).thenReturn(ListSource.OFAC_SDN);
        when(failingProvider.fetch())
                .thenThrow(new ListIngestionException("Network error", ListSource.OFAC_SDN));
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(failingProvider));

        assertThat(orchestrator.status(ListSource.OFAC_SDN, 0)).isEqualTo("EMPTY");
        assertThat(orchestrator.lastResult(ListSource.OFAC_SDN)).isEmpty();

        orchestrator.ingest(new InMemoryEntityIndex());

        assertThat(orchestrator.status(ListSource.OFAC_SDN, 0)).isEqualTo("FAILED");
        assertThat(orchestrator.status(ListSource.OFAC_SDN, 12)).isEqualTo("FAILED");
        assertThat(orchestrator.lastResult(ListSource.OFAC_SDN))
                .get()
                .satisfies(r -> assertThat(r.error()).isPresent());
    }

    @Test
    void shouldReportLoadedStatusWhenLastFetchSucceeded() {
        ListProvider provider = mockProvider(ListSource.UN_CONSOLIDATED, 3);
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(provider));

        orchestrator.ingest(new InMemoryEntityIndex());

        assertThat(orchestrator.status(ListSource.UN_CONSOLIDATED, 3)).isEqualTo("LOADED");
        assertThat(orchestrator.status(ListSource.UN_CONSOLIDATED, 0)).isEqualTo("EMPTY");
    }

    @Test
    void shouldThrowForEmptyProviders() {
        assertThatThrownBy(() -> new IngestionOrchestrator(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one");
    }

    @Test
    void shouldThrowForNullProviders() {
        assertThatThrownBy(() -> new IngestionOrchestrator(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldReportDuration() {
        ListProvider provider = mockProvider(ListSource.OFAC_SDN, 1);
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(provider));
        EntityIndex index = new InMemoryEntityIndex();

        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.totalDuration()).isNotNull();
        assertThat(report.totalDuration().toMillis()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void shouldRemoveDelistedEntitiesWhenSourceIsRefreshed() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 3);
        ListProvider eu = mockProvider(ListSource.EU_CONSOLIDATED, 2);
        List<SanctionedEntity> firstFetch = ofac.fetch();
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(ofac, eu));
        EntityIndex index = new InMemoryEntityIndex();
        orchestrator.ingest(index);

        when(ofac.fetch()).thenReturn(firstFetch.subList(0, 2));
        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.results().get(ListSource.OFAC_SDN).removedCount()).isEqualTo(1);
        assertThat(index.findById("OFAC_SDN-3")).isEmpty();
        assertThat(index.findBySource(ListSource.OFAC_SDN)).hasSize(2);
        assertThat(index.findBySource(ListSource.EU_CONSOLIDATED)).hasSize(2);
    }

    @Test
    void shouldKeepPreviousEntitiesWhenRefreshReturnsNothing() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 3);
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(ofac));
        EntityIndex index = new InMemoryEntityIndex();
        orchestrator.ingest(index);

        when(ofac.fetch()).thenReturn(List.of());
        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.results().get(ListSource.OFAC_SDN).status())
                .isEqualTo(ProviderResult.Status.FAILED);
        assertThat(index.findBySource(ListSource.OFAC_SDN)).hasSize(3);
    }

    @Test
    void shouldRecordProvenanceAndKeepFirstSeenAcrossRefreshes() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 1);
        when(ofac.metadata())
                .thenReturn(
                        new ListMetadata(
                                ListSource.OFAC_SDN,
                                Instant.now(),
                                null,
                                null,
                                URI.create("https://example.org/sdn.xml"),
                                1));
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(ofac));
        EntityIndex index = new InMemoryEntityIndex();
        orchestrator.ingest(index);
        Provenance first =
                index.findById("OFAC_SDN-1").orElseThrow().provenance().getFirst().provenance();

        orchestrator.ingest(index);
        Provenance second =
                index.findById("OFAC_SDN-1").orElseThrow().provenance().getFirst().provenance();

        assertThat(first.sourceUrl()).isEqualTo("https://example.org/sdn.xml");
        assertThat(first.source()).isEqualTo(ListSource.OFAC_SDN);
        assertThat(second.firstSeen()).isEqualTo(first.firstSeen());
        assertThat(second.lastSeen()).isAfterOrEqualTo(first.lastSeen());
    }

    @Test
    void shouldKeepPreviousListAndAlertOnSharpDrop() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 30);
        List<SanctionedEntity> full = ofac.fetch();
        List<IngestionAlert> alerts = new java.util.ArrayList<>();
        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(ofac))
                        .withDropGuard(0.5, 20)
                        .onAlert(alerts::add);
        EntityIndex index = new InMemoryEntityIndex();
        orchestrator.ingest(index);

        when(ofac.fetch()).thenReturn(full.subList(0, 10));
        IngestionReport report = orchestrator.ingest(index);

        assertThat(report.results().get(ListSource.OFAC_SDN).status())
                .isEqualTo(ProviderResult.Status.FAILED);
        assertThat(index.findBySource(ListSource.OFAC_SDN)).hasSize(30);
        assertThat(alerts)
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.kind()).isEqualTo(IngestionAlert.Kind.SHARP_DROP);
                            assertThat(a.previousCount()).isEqualTo(30);
                            assertThat(a.fetchedCount()).isEqualTo(10);
                        });
        assertThat(orchestrator.recentAlerts()).hasSize(1);
    }

    @Test
    void shouldAcceptDropWithinGuard() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 30);
        List<SanctionedEntity> full = ofac.fetch();
        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(ofac)).withDropGuard(0.5, 20);
        EntityIndex index = new InMemoryEntityIndex();
        orchestrator.ingest(index);

        when(ofac.fetch()).thenReturn(full.subList(0, 20));
        orchestrator.ingest(index);

        assertThat(index.findBySource(ListSource.OFAC_SDN)).hasSize(20);
        assertThat(orchestrator.recentAlerts()).isEmpty();
    }

    @Test
    void shouldAlertWhenFetchFails() {
        ListProvider failing = mock(ListProvider.class);
        when(failing.source()).thenReturn(ListSource.OFAC_SDN);
        when(failing.fetch())
                .thenThrow(new ListIngestionException("Network error", ListSource.OFAC_SDN));
        IngestionOrchestrator orchestrator = new IngestionOrchestrator(List.of(failing));

        orchestrator.ingest(new InMemoryEntityIndex());

        assertThat(orchestrator.recentAlerts())
                .singleElement()
                .satisfies(a -> assertThat(a.kind()).isEqualTo(IngestionAlert.Kind.FETCH_FAILED));
    }

    @Test
    void shouldNumberDatasetVersionsWithWhatChanged() throws Exception {
        ListProvider ofac = mockProvider(ListSource.OFAC_SDN, 3);
        List<SanctionedEntity> first = ofac.fetch();
        dev.sieve.ingest.dataset.DatasetVersions versions =
                new dev.sieve.ingest.dataset.DatasetVersions(null);
        IngestionOrchestrator orchestrator =
                new IngestionOrchestrator(List.of(ofac)).withDatasetVersions(versions);
        EntityIndex index = new InMemoryEntityIndex();

        orchestrator.ingest(index);
        orchestrator.ingest(index);
        when(ofac.fetch()).thenReturn(first.subList(0, 2));
        orchestrator.ingest(index);

        assertThat(versions.all()).hasSize(2);
        assertThat(versions.get(1).orElseThrow().added()).isEqualTo(3);
        dev.sieve.ingest.dataset.DatasetVersion second = versions.current().orElseThrow();
        assertThat(second.number()).isEqualTo(2);
        assertThat(second.sources().get(ListSource.OFAC_SDN).removed())
                .containsExactly("OFAC_SDN-3");
        assertThat(second.totalEntities()).isEqualTo(2);
    }

    private ListProvider mockProvider(ListSource source, int entityCount) {
        ListProvider provider = mock(ListProvider.class);
        when(provider.source()).thenReturn(source);

        List<SanctionedEntity> entities =
                java.util.stream.IntStream.rangeClosed(1, entityCount)
                        .mapToObj(
                                i -> {
                                    NameInfo name =
                                            new NameInfo(
                                                    "Entity " + source.name() + "-" + i,
                                                    null,
                                                    null,
                                                    null,
                                                    null,
                                                    NameType.PRIMARY,
                                                    NameStrength.STRONG,
                                                    ScriptType.LATIN);
                                    return new SanctionedEntity(
                                            source.name() + "-" + i,
                                            EntityType.INDIVIDUAL,
                                            source,
                                            name,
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
                                })
                        .toList();

        when(provider.fetch()).thenReturn(entities);
        when(provider.metadata())
                .thenReturn(
                        new ListMetadata(
                                source,
                                Instant.now(),
                                null,
                                null,
                                java.net.URI.create("https://test/" + source.name()),
                                entityCount));

        return provider;
    }
}
