package dev.sieve.ingest.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetVersionsTest {

    @TempDir Path dir;

    @Test
    void shouldCountContentChangesButNotFetchTime() {
        EntityIndex index = new InMemoryEntityIndex();
        index.replaceSource(
                ListSource.OFAC_SDN, List.of(entity("A", "Ivan Petrov", Instant.EPOCH)));
        DatasetVersions versions = new DatasetVersions(null);
        versions.baseline(index);

        index.replaceSource(
                ListSource.OFAC_SDN, List.of(entity("A", "Ivan Petrov", Instant.now())));
        assertThat(versions.record(index, List.of(ListSource.OFAC_SDN))).isEmpty();

        index.replaceSource(
                ListSource.OFAC_SDN, List.of(entity("A", "Ivan PETROV Jr", Instant.now())));
        DatasetVersion v = versions.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();

        assertThat(v.number()).isEqualTo(1);
        assertThat(v.sources().get(ListSource.OFAC_SDN).changed()).containsExactly("A");
        assertThat(v.added()).isZero();
        assertThat(v.label()).startsWith("v1:").hasSize(3 + 16);
    }

    @Test
    void shouldGiveTheSameContentDigestForTheSameRecords() {
        EntityIndex index = new InMemoryEntityIndex();
        DatasetVersions versions = new DatasetVersions(null);
        versions.baseline(index);
        index.replaceSource(
                ListSource.OFAC_SDN,
                List.of(entity("A", "Ivan Petrov", Instant.EPOCH), entity("B", "Olga", null)));
        DatasetVersion v = versions.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();

        assertThat(DatasetVersions.contentDigestOf(index.all())).isEqualTo(v.contentDigest());
        assertThat(DatasetVersions.contentDigestOf(List.of(entity("A", "Ivan Petrov", null))))
                .isNotEqualTo(v.contentDigest());
    }

    @Test
    void shouldContinueNumberingAfterRestart() {
        Path file = dir.resolve("versions.jsonl");
        EntityIndex index = new InMemoryEntityIndex();
        DatasetVersions first = new DatasetVersions(file);
        first.baseline(index);
        index.replaceSource(
                ListSource.OFAC_SDN, List.of(entity("A", "Ivan Petrov", Instant.EPOCH)));
        DatasetVersion v1 = first.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();

        DatasetVersions reopened = new DatasetVersions(file);
        reopened.baseline(index);
        index.replaceSource(
                ListSource.OFAC_SDN,
                List.of(
                        entity("A", "Ivan Petrov", Instant.EPOCH),
                        entity("B", "Olga Sidorova", Instant.EPOCH)));
        DatasetVersion v2 = reopened.record(index, List.of(ListSource.OFAC_SDN)).orElseThrow();

        assertThat(reopened.get(1)).contains(v1);
        assertThat(v2.number()).isEqualTo(2);
        assertThat(v2.sources().get(ListSource.OFAC_SDN).added()).containsExactly("B");
        assertThat(reopened.since(1)).containsExactly(v2);
    }

    private static SanctionedEntity entity(String id, String name, Instant updated) {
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
                updated);
    }
}
