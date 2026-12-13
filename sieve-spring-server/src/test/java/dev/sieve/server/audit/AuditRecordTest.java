package dev.sieve.server.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditRecordTest {

    static AuditEntry entry(String query) {
        return new AuditEntry(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                Instant.parse("2026-12-13T08:00:00.123456789Z"),
                "NAME",
                null,
                "analyst",
                null,
                query,
                "NO_MATCH",
                0,
                null,
                0.8,
                "sieve dev CompositeMatchEngine",
                "abcdef0123456789",
                3,
                "{\"name\":\"" + query + "\"}",
                "[]",
                "{\"entities\":0}");
    }

    @Test
    void shouldKeepTimeToTheMicrosecondWhenCreated() {
        assertThat(entry("A").recordedAt()).isEqualTo(Instant.parse("2026-12-13T08:00:00.123456Z"));
    }

    @Test
    void shouldMatchItsHashWhenUnchanged() {
        AuditRecord rec = AuditRecord.seal(1, entry("John Doe"), AuditRecord.GENESIS_HASH);

        assertThat(rec.hash()).hasSize(64).isNotEqualTo(AuditRecord.GENESIS_HASH);
        assertThat(rec.hashMatches()).isTrue();
    }

    @Test
    void shouldNotMatchItsHashWhenContentChanges() {
        AuditRecord rec = AuditRecord.seal(1, entry("John Doe"), AuditRecord.GENESIS_HASH);
        AuditRecord changed = new AuditRecord(1, entry("Jane Doe"), rec.prevHash(), rec.hash());

        assertThat(changed.hashMatches()).isFalse();
    }

    @Test
    void shouldHashDifferentlyWhenPreviousHashOrPositionDiffers() {
        String a = AuditRecord.hashOf(1, entry("X"), AuditRecord.GENESIS_HASH);

        assertThat(AuditRecord.hashOf(2, entry("X"), AuditRecord.GENESIS_HASH)).isNotEqualTo(a);
        assertThat(AuditRecord.hashOf(1, entry("X"), "1".repeat(64))).isNotEqualTo(a);
    }

    @Test
    void shouldTellAMissingValueFromTheTextNull() {
        AuditEntry base = entry("X");
        AuditEntry withNullText =
                new AuditEntry(
                        base.id(),
                        base.recordedAt(),
                        base.kind(),
                        base.batchId(),
                        base.actor(),
                        "null",
                        base.query(),
                        base.outcome(),
                        base.matchCount(),
                        base.topScore(),
                        base.threshold(),
                        base.algorithmVersion(),
                        base.datasetVersion(),
                        base.durationMs(),
                        base.request(),
                        base.result(),
                        base.dataset());

        assertThat(AuditRecord.hashOf(1, withNullText, AuditRecord.GENESIS_HASH))
                .isNotEqualTo(AuditRecord.hashOf(1, base, AuditRecord.GENESIS_HASH));
    }
}
