package dev.sieve.server.audit;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The screening audit trail, stored in PostgreSQL table {@code screening_audit}.
 *
 * <p>Records are only ever appended. Each append locks the chain head, so records from several
 * threads or servers get consecutive positions and each hash links to the one before.
 */
public class AuditTrail {

    private static final int FETCH_SIZE = 1000;
    private static final String COLUMNS =
            "seq, id, recorded_at, kind, batch_id, actor, reference, query, outcome, match_count,"
                    + " top_score, threshold, algorithm_version, dataset_version, duration_ms,"
                    + " request, result, dataset, prev_hash, hash";
    private static final RowMapper<AuditRecord> ROW = (rs, i) -> read(rs);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    /**
     * Creates the trail.
     *
     * @param jdbc access to the database
     * @param transactions runs each append in one transaction
     */
    public AuditTrail(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transactions = Objects.requireNonNull(transactions, "transactions must not be null");
    }

    /**
     * Appends screenings to the trail in one transaction, in the given order.
     *
     * @param entries the screenings
     * @return the stored records
     */
    public List<AuditRecord> append(List<AuditEntry> entries) {
        Objects.requireNonNull(entries, "entries must not be null");
        if (entries.isEmpty()) {
            return List.of();
        }
        return transactions.execute(
                status -> {
                    Map<String, Object> head =
                            jdbc.queryForMap(
                                    "SELECT seq, hash FROM screening_audit_head WHERE id = 1"
                                            + " FOR UPDATE");
                    long seq = ((Number) head.get("seq")).longValue();
                    String prev = ((String) head.get("hash")).trim();
                    List<AuditRecord> stored = new ArrayList<>(entries.size());
                    for (AuditEntry entry : entries) {
                        AuditRecord rec = AuditRecord.seal(++seq, entry, prev);
                        insert(rec);
                        stored.add(rec);
                        prev = rec.hash();
                    }
                    jdbc.update(
                            "UPDATE screening_audit_head SET seq = ?, hash = ? WHERE id = 1",
                            seq,
                            prev);
                    return stored;
                });
    }

    /**
     * Finds one record by id.
     *
     * @param id the record id
     * @return the record, if stored
     */
    public Optional<AuditRecord> find(UUID id) {
        return jdbc
                .query("SELECT " + COLUMNS + " FROM screening_audit WHERE id = ?", ROW, id)
                .stream()
                .findFirst();
    }

    /**
     * Lists records, newest first.
     *
     * @param filter which records to return
     * @param beforeSeq only records before this position, for paging, or {@code null}
     * @param limit how many at most
     * @return the records
     */
    public List<AuditRecord> list(AuditFilter filter, Long beforeSeq, int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM screening_audit");
        where(sql, args, filter);
        if (beforeSeq != null) {
            sql.append(args.isEmpty() ? " WHERE" : " AND").append(" seq < ?");
            args.add(beforeSeq);
        }
        sql.append(" ORDER BY seq DESC LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), ROW, args.toArray());
    }

    /**
     * Hands every matching record to the consumer, oldest first, without holding them in memory.
     *
     * @param filter which records to export
     * @param consumer receives each record
     */
    public void export(AuditFilter filter, Consumer<AuditRecord> consumer) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM screening_audit");
        where(sql, args, filter);
        sql.append(" ORDER BY seq");
        transactions.executeWithoutResult(
                status -> {
                    jdbc.setFetchSize(FETCH_SIZE);
                    jdbc.query(
                            sql.toString(),
                            (RowCallbackHandler) rs -> consumer.accept(read(rs)),
                            args.toArray());
                });
    }

    /**
     * Checks the whole chain: positions run 1, 2, 3 without gaps, each record's hash matches its
     * content and names the record before, and the chain head matches the last record.
     *
     * @return the result
     */
    public ChainVerification verify() {
        // Read the head first: rows up to its position are committed with it, so appends that
        // land while the check runs are left for the next check.
        Map<String, Object> head =
                jdbc.queryForMap("SELECT seq, hash FROM screening_audit_head WHERE id = 1");
        long headSeq = ((Number) head.get("seq")).longValue();
        String headHash = ((String) head.get("hash")).trim();
        // After a retention purge the chain starts after the last removed record.
        Optional<Checkpoint> checkpoint = lastPurge();
        Long purgedUpTo = checkpoint.map(Checkpoint::seq).orElse(null);
        long[] last = {checkpoint.map(Checkpoint::seq).orElse(0L)};
        long[] checked = {0};
        String[] prev = {checkpoint.map(Checkpoint::hash).orElse(AuditRecord.GENESIS_HASH)};
        ChainVerification[] failure = {null};
        transactions.executeWithoutResult(
                status -> {
                    jdbc.setFetchSize(FETCH_SIZE);
                    jdbc.query(
                            "SELECT "
                                    + COLUMNS
                                    + " FROM screening_audit WHERE seq <= ? ORDER BY seq",
                            (RowCallbackHandler)
                                    rs -> {
                                        if (failure[0] != null) {
                                            return;
                                        }
                                        AuditRecord rec = read(rs);
                                        long expected = last[0] + 1;
                                        String problem = null;
                                        if (rec.seq() != expected) {
                                            problem = "record " + expected + " is missing";
                                        } else if (!rec.prevHash().equals(prev[0])) {
                                            problem = "does not link to the record before";
                                        } else if (!rec.hashMatches()) {
                                            problem = "content does not match its hash";
                                        }
                                        if (problem != null) {
                                            failure[0] =
                                                    new ChainVerification(
                                                            false,
                                                            checked[0],
                                                            prev[0],
                                                            expected,
                                                            problem,
                                                            purgedUpTo);
                                            return;
                                        }
                                        checked[0]++;
                                        last[0] = rec.seq();
                                        prev[0] = rec.hash();
                                    },
                            headSeq);
                });
        if (failure[0] != null) {
            return failure[0];
        }
        if (headSeq != last[0] || !headHash.equals(prev[0])) {
            return new ChainVerification(
                    false,
                    checked[0],
                    prev[0],
                    last[0] + 1,
                    "the chain head says "
                            + headSeq
                            + " records but the last stored is "
                            + last[0]
                            + ": the latest records were removed",
                    purgedUpTo);
        }
        return new ChainVerification(true, checked[0], headHash, null, null, purgedUpTo);
    }

    /**
     * Removes records recorded before the cutoff, oldest first, and leaves a checkpoint with the
     * position and hash of the last one removed so the rest of the chain still verifies. Only an
     * unbroken run from the start of the trail is removed: a record kept stops the purge there.
     *
     * @param cutoff records recorded before this time are removed
     * @return the number of records removed
     */
    public long purgeRecordedBefore(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff must not be null");
        Long removed =
                transactions.execute(
                        status -> {
                            // Lock the head so no append runs while records are removed.
                            Map<String, Object> head =
                                    jdbc.queryForMap(
                                            "SELECT seq FROM screening_audit_head WHERE id = 1"
                                                    + " FOR UPDATE");
                            long headSeq = ((Number) head.get("seq")).longValue();
                            Long firstKept =
                                    jdbc.queryForObject(
                                            "SELECT MIN(seq) FROM screening_audit"
                                                    + " WHERE recorded_at >= ?",
                                            Long.class,
                                            Timestamp.from(cutoff));
                            long upTo = firstKept == null ? headSeq : firstKept - 1;
                            long from = lastPurge().map(Checkpoint::seq).orElse(0L);
                            if (upTo <= from) {
                                return 0L;
                            }
                            String hash =
                                    jdbc.queryForObject(
                                                    "SELECT hash FROM screening_audit WHERE seq = ?",
                                                    String.class,
                                                    upTo)
                                            .trim();
                            jdbc.execute("SET LOCAL sieve.audit_purge = 'on'");
                            long count =
                                    jdbc.update("DELETE FROM screening_audit WHERE seq <= ?", upTo);
                            jdbc.update(
                                    "INSERT INTO screening_audit_purge (purged_at, older_than,"
                                            + " up_to_seq, up_to_hash, records) VALUES (?, ?, ?, ?, ?)",
                                    Timestamp.from(Instant.now()),
                                    Timestamp.from(cutoff),
                                    upTo,
                                    hash,
                                    count);
                            return count;
                        });
        return removed == null ? 0 : removed;
    }

    private Optional<Checkpoint> lastPurge() {
        return jdbc
                .query(
                        "SELECT up_to_seq, up_to_hash FROM screening_audit_purge"
                                + " ORDER BY id DESC LIMIT 1",
                        (rs, i) -> new Checkpoint(rs.getLong(1), rs.getString(2).trim()))
                .stream()
                .findFirst();
    }

    private record Checkpoint(long seq, String hash) {}

    private void insert(AuditRecord rec) {
        AuditEntry e = rec.entry();
        jdbc.update(
                "INSERT INTO screening_audit ("
                        + COLUMNS
                        + ") VALUES"
                        + " (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rec.seq(),
                e.id(),
                Timestamp.from(e.recordedAt()),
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
                e.dataset(),
                rec.prevHash(),
                rec.hash());
    }

    private static void where(StringBuilder sql, List<Object> args, AuditFilter f) {
        List<String> clauses = new ArrayList<>();
        if (f.from() != null) {
            clauses.add("recorded_at >= ?");
            args.add(Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            clauses.add("recorded_at < ?");
            args.add(Timestamp.from(f.to()));
        }
        if (f.query() != null) {
            clauses.add("query ILIKE ?");
            args.add("%" + escapeLike(f.query()) + "%");
        }
        if (f.outcome() != null) {
            clauses.add("outcome = ?");
            args.add(f.outcome());
        }
        if (f.actor() != null) {
            clauses.add("actor = ?");
            args.add(f.actor());
        }
        if (f.reference() != null) {
            clauses.add("reference = ?");
            args.add(f.reference());
        }
        if (!clauses.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", clauses));
        }
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static AuditRecord read(ResultSet rs) throws SQLException {
        Number topScore = (Number) rs.getObject("top_score");
        AuditEntry entry =
                new AuditEntry(
                        rs.getObject("id", UUID.class),
                        rs.getTimestamp("recorded_at").toInstant(),
                        rs.getString("kind"),
                        rs.getObject("batch_id", UUID.class),
                        rs.getString("actor"),
                        rs.getString("reference"),
                        rs.getString("query"),
                        rs.getString("outcome"),
                        rs.getInt("match_count"),
                        topScore == null ? null : topScore.doubleValue(),
                        rs.getDouble("threshold"),
                        rs.getString("algorithm_version"),
                        rs.getString("dataset_version"),
                        rs.getLong("duration_ms"),
                        rs.getString("request"),
                        rs.getString("result"),
                        rs.getString("dataset"));
        return new AuditRecord(
                rs.getLong("seq"),
                entry,
                rs.getString("prev_hash").trim(),
                rs.getString("hash").trim());
    }

    /**
     * Which records to list or export. Every field is optional.
     *
     * @param from recorded at or after
     * @param to recorded before
     * @param query screened value contains this text, any case
     * @param outcome {@code MATCH} or {@code NO_MATCH}
     * @param actor exactly this actor
     * @param reference exactly this reference
     */
    public record AuditFilter(
            Instant from,
            Instant to,
            String query,
            String outcome,
            String actor,
            String reference) {

        /** Every record. */
        public static final AuditFilter ALL = new AuditFilter(null, null, null, null, null, null);
    }
}
