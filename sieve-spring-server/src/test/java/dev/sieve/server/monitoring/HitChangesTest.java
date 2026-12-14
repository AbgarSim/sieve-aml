package dev.sieve.server.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class HitChangesTest {

    private static MonitoringHit stored(String id, double score, String digest) {
        return new MonitoringHit(
                "OFAC_SDN", id, "Name " + id, score, digest, Instant.EPOCH, "v1:a");
    }

    private static HitChanges.Found found(String id, double score, String digest) {
        return new HitChanges.Found("OFAC_SDN", id, "Name " + id, score, digest);
    }

    @Test
    void shouldReportNewChangedAndRemovedHits() {
        List<HitChanges.Change> changes =
                HitChanges.between(
                        List.of(
                                stored("1", 0.9, "aaaaaaaaaaaaaaaa"),
                                stored("2", 0.95, "bbbbbbbbbbbbbbbb")),
                        List.of(
                                found("1", 0.91, "cccccccccccccccc"),
                                found("3", 0.88, "dddddddddddddddd")));

        assertThat(changes)
                .extracting(HitChanges.Change::change, HitChanges.Change::entityId)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("CHANGED", "1"),
                        org.assertj.core.groups.Tuple.tuple("NEW", "3"),
                        org.assertj.core.groups.Tuple.tuple("REMOVED", "2"));
        assertThat(changes.get(0).previousScore()).isEqualTo(0.9);
        assertThat(changes.get(0).score()).isEqualTo(0.91);
        assertThat(changes.get(1).previousScore()).isNull();
        assertThat(changes.get(2).score()).isNull();
    }

    @Test
    void shouldIgnoreAScoreThatMovedOnAnUnchangedRecord() {
        assertThat(
                        HitChanges.between(
                                List.of(stored("1", 0.9, "aaaaaaaaaaaaaaaa")),
                                List.of(found("1", 0.93, "aaaaaaaaaaaaaaaa"))))
                .isEmpty();
    }
}
