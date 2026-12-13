package dev.sieve.server.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.sieve.server.audit.AuditTrail.AuditFilter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs the audit trail against a real PostgreSQL database. Set {@code SIEVE_TEST_DB_URL} (with
 * {@code SIEVE_TEST_DB_USER} and {@code SIEVE_TEST_DB_PASSWORD}) to an empty database to run it; CI
 * provides one. Without it the tests are skipped.
 */
class AuditTrailIT {

    private AuditTrail trail;
    private JdbcTemplate jdbc;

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
        jdbc = new JdbcTemplate(dataSource);
        trail =
                new AuditTrail(
                        jdbc,
                        new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    private static AuditEntry entry(String query, String outcome, String actor) {
        return new AuditEntry(
                UUID.randomUUID(),
                Instant.now(),
                "NAME",
                null,
                actor,
                null,
                query,
                outcome,
                outcome.equals("MATCH") ? 1 : 0,
                outcome.equals("MATCH") ? 0.91 : null,
                0.8,
                "sieve dev CompositeMatchEngine",
                "abcdef0123456789",
                2,
                "{\"name\":\"" + query + "\"}",
                "[]",
                "{\"entities\":1}");
    }

    @Test
    void shouldChainRecordsAndReadThemBackUnchanged() {
        List<AuditRecord> stored =
                trail.append(
                        List.of(
                                entry("John Doe", "MATCH", "a"),
                                entry("Jane Roe", "NO_MATCH", "b")));

        assertThat(stored).extracting(AuditRecord::seq).containsExactly(1L, 2L);
        assertThat(stored.get(0).prevHash()).isEqualTo(AuditRecord.GENESIS_HASH);
        assertThat(stored.get(1).prevHash()).isEqualTo(stored.get(0).hash());
        assertThat(trail.find(stored.get(0).entry().id())).contains(stored.get(0));
        assertThat(trail.verify())
                .isEqualTo(new ChainVerification(true, 2, stored.get(1).hash(), null, null));
    }

    @Test
    void shouldFilterAndPageNewestFirst() {
        trail.append(List.of(entry("John Doe", "MATCH", "a")));
        trail.append(List.of(entry("Jane Roe", "NO_MATCH", "b")));
        trail.append(List.of(entry("Johnny 100%_x", "MATCH", "a")));

        assertThat(trail.list(AuditFilter.ALL, null, 2))
                .extracting(AuditRecord::seq)
                .containsExactly(3L, 2L);
        assertThat(trail.list(AuditFilter.ALL, 2L, 10))
                .extracting(AuditRecord::seq)
                .containsExactly(1L);
        assertThat(trail.list(new AuditFilter(null, null, "JOHN", "MATCH", "a", null), null, 10))
                .extracting(AuditRecord::seq)
                .containsExactly(3L, 1L);
        assertThat(trail.list(new AuditFilter(null, null, "100%_", null, null, null), null, 10))
                .extracting(AuditRecord::seq)
                .containsExactly(3L);
        List<Long> exported = new ArrayList<>();
        trail.export(AuditFilter.ALL, r -> exported.add(r.seq()));
        assertThat(exported).containsExactly(1L, 2L, 3L);
    }

    @Test
    void shouldRefuseUpdateDeleteAndTruncate() {
        trail.append(List.of(entry("John Doe", "MATCH", "a")));

        assertThatThrownBy(() -> jdbc.update("UPDATE screening_audit SET outcome = 'NO_MATCH'"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM screening_audit"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE screening_audit"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void shouldFindAChangedRecordWhenTriggersWereBypassed() {
        trail.append(
                List.of(
                        entry("John Doe", "MATCH", "a"),
                        entry("Jane Roe", "MATCH", "a"),
                        entry("Max Moe", "MATCH", "a")));

        jdbc.execute("ALTER TABLE screening_audit DISABLE TRIGGER USER");
        jdbc.update("UPDATE screening_audit SET outcome = 'NO_MATCH' WHERE seq = 2");
        jdbc.execute("ALTER TABLE screening_audit ENABLE TRIGGER USER");

        ChainVerification check = trail.verify();
        assertThat(check.intact()).isFalse();
        assertThat(check.firstBadSeq()).isEqualTo(2L);
        assertThat(check.problem()).contains("hash");
    }

    @Test
    void shouldFindRemovedRecordsInTheMiddleAndAtTheEnd() {
        trail.append(
                List.of(
                        entry("A", "MATCH", "a"),
                        entry("B", "MATCH", "a"),
                        entry("C", "MATCH", "a")));
        jdbc.execute("ALTER TABLE screening_audit DISABLE TRIGGER USER");
        jdbc.update("DELETE FROM screening_audit WHERE seq = 3");
        jdbc.execute("ALTER TABLE screening_audit ENABLE TRIGGER USER");

        assertThat(trail.verify().problem()).contains("removed");

        jdbc.execute("ALTER TABLE screening_audit DISABLE TRIGGER USER");
        jdbc.update("DELETE FROM screening_audit WHERE seq = 1");
        jdbc.execute("ALTER TABLE screening_audit ENABLE TRIGGER USER");

        ChainVerification check = trail.verify();
        assertThat(check.intact()).isFalse();
        assertThat(check.firstBadSeq()).isEqualTo(1L);
    }

    @Test
    void shouldKeepOneUnbrokenChainUnderConcurrentAppends() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            int n = i;
            futures.add(pool.submit(() -> trail.append(List.of(entry("N" + n, "NO_MATCH", "t")))));
        }
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        ChainVerification check = trail.verify();
        assertThat(check.intact()).isTrue();
        assertThat(check.records()).isEqualTo(40);
    }

    private static AuditEntry entryAt(String query, Instant at) {
        AuditEntry e = entry(query, "NO_MATCH", "a");
        return new AuditEntry(
                e.id(),
                at,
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
                e.result(),
                e.dataset());
    }

    @Test
    void shouldPurgeOldRecordsAndStillVerifyTheRest() {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        trail.append(
                List.of(
                        entryAt("old 1", now.minusSeconds(400 * 86400L)),
                        entryAt("old 2", now.minusSeconds(380 * 86400L)),
                        entryAt("new 1", now.minusSeconds(10 * 86400L))));

        long removed = trail.purgeRecordedBefore(now.minusSeconds(365 * 86400L));
        trail.append(List.of(entryAt("new 2", now)));

        assertThat(removed).isEqualTo(2);
        assertThat(trail.list(AuditFilter.ALL, null, 10))
                .extracting(AuditRecord::seq)
                .containsExactly(4L, 3L);
        ChainVerification check = trail.verify();
        assertThat(check.intact()).isTrue();
        assertThat(check.records()).isEqualTo(2);
        assertThat(check.purgedUpTo()).isEqualTo(2L);
        assertThat(trail.purgeRecordedBefore(now.minusSeconds(365 * 86400L))).isZero();
    }

    @Test
    void shouldStopThePurgeAtTheFirstKeptRecord() {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        trail.append(
                List.of(
                        entryAt("old", now.minusSeconds(400 * 86400L)),
                        entryAt("new", now.minusSeconds(86400L)),
                        entryAt("old again", now.minusSeconds(400 * 86400L))));

        assertThat(trail.purgeRecordedBefore(now.minusSeconds(365 * 86400L))).isEqualTo(1);
        assertThat(trail.verify().intact()).isTrue();
    }

    @Test
    void shouldStillRefuseDeleteOutsideThePurgeAndKeepCheckpointsAppendOnly() {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        trail.append(List.of(entryAt("old", now.minusSeconds(400 * 86400L))));
        trail.purgeRecordedBefore(now);
        trail.append(List.of(entryAt("new", now)));

        assertThatThrownBy(() -> jdbc.update("DELETE FROM screening_audit"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM screening_audit_purge"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE screening_audit_purge SET records = 0"))
                .hasMessageContaining("append-only");
    }
}
