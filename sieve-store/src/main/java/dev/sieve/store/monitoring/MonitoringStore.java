package dev.sieve.store.monitoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The monitored portfolio in PostgreSQL: customers, their current hits and the append-only log of
 * changes (tables {@code monitored_customer}, {@code monitoring_hit}, {@code monitoring_event}).
 */
public class MonitoringStore {

    private static final String CUSTOMER_COLUMNS =
            "reference, request, added_at, added_by, last_screened_at, last_dataset_version,"
                    + " last_audit_id";
    private static final String EVENT_COLUMNS =
            "id, at, run_id, cause, reference, change, list_source, entity_id, name, score,"
                    + " previous_score, dataset_version, audit_id, cleared";

    private static final TypeReference<Map<String, Object>> REQUEST = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbc access to the database
     * @param transactions runs each customer's update in one transaction
     * @param objectMapper writes and reads the stored screening requests
     */
    public MonitoringStore(
            JdbcTemplate jdbc, TransactionTemplate transactions, ObjectMapper objectMapper) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transactions = Objects.requireNonNull(transactions, "transactions must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * What one screening of a customer found, ready to be stored.
     *
     * @param reference the customer
     * @param request the request it was screened with
     * @param actor who asked, for a customer being added; {@code null} for a monitoring run
     * @param found the hits, in result order
     * @param at when it was screened
     * @param cause why it was screened: {@code ADDED}, {@code UPDATED}, {@code DATASET} or {@code
     *     MANUAL}
     * @param runId the monitoring run, or {@code null}
     * @param datasetVersion the dataset version screened against, or {@code null}
     * @param auditId the screening's audit record, or {@code null}
     * @param cleared {@code LIST/id} of the hits the customer is cleared for
     */
    record Screened(
            String reference,
            Map<String, Object> request,
            String actor,
            List<HitChanges.Found> found,
            Instant at,
            String cause,
            UUID runId,
            String datasetVersion,
            UUID auditId,
            java.util.Set<String> cleared) {}

    /**
     * Number of monitored customers.
     *
     * @return the count
     */
    public long count() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM monitored_customer", Long.class);
        return n == null ? 0 : n;
    }

    /**
     * Finds one customer.
     *
     * @param reference the customer's reference
     * @return the customer, if monitored
     */
    public Optional<MonitoredCustomer> find(String reference) {
        return jdbc
                .query(
                        "SELECT "
                                + CUSTOMER_COLUMNS
                                + " FROM monitored_customer WHERE reference = ?",
                        (rs, i) -> customer(rs),
                        reference)
                .stream()
                .findFirst();
    }

    /**
     * Lists customers in reference order.
     *
     * @param after only references after this one, for paging, or {@code null}
     * @param limit how many at most
     * @return the customers
     */
    public List<MonitoredCustomer> list(String after, int limit) {
        if (after == null) {
            return jdbc.query(
                    "SELECT "
                            + CUSTOMER_COLUMNS
                            + " FROM monitored_customer ORDER BY reference LIMIT ?",
                    (rs, i) -> customer(rs),
                    limit);
        }
        return jdbc.query(
                "SELECT "
                        + CUSTOMER_COLUMNS
                        + " FROM monitored_customer WHERE reference > ? ORDER BY reference LIMIT ?",
                (rs, i) -> customer(rs),
                after,
                limit);
    }

    /**
     * The hits a customer has now, best first.
     *
     * @param reference the customer
     * @return the hits
     */
    public List<MonitoringHit> hits(String reference) {
        return jdbc.query(
                "SELECT list_source, entity_id, name, score, record_digest, first_seen_at,"
                        + " first_dataset_version FROM monitoring_hit WHERE reference = ?"
                        + " ORDER BY score DESC, list_source, entity_id",
                (rs, i) ->
                        new MonitoringHit(
                                rs.getString("list_source"),
                                rs.getString("entity_id"),
                                rs.getString("name"),
                                rs.getDouble("score"),
                                rs.getString("record_digest"),
                                instant(rs, "first_seen_at"),
                                rs.getString("first_dataset_version")),
                reference);
    }

    /**
     * Stops monitoring a customer and drops their hits; their events stay.
     *
     * @param reference the customer
     * @return whether the customer was monitored
     */
    public boolean delete(String reference) {
        return jdbc.update("DELETE FROM monitored_customer WHERE reference = ?", reference) > 0;
    }

    /**
     * Stores a screening of a customer: adds or updates the customer when {@code cause} is {@code
     * ADDED} or {@code UPDATED}, replaces their hits and logs every change, in one transaction. A
     * monitoring run for a customer removed meanwhile stores nothing.
     *
     * @param s the screening
     * @return the logged changes
     */
    List<MonitoringEvent> store(Screened s) {
        List<MonitoringEvent> events =
                transactions.execute(
                        status -> {
                            Timestamp at = Timestamp.from(s.at().truncatedTo(ChronoUnit.MICROS));
                            if (s.runId() == null) {
                                jdbc.update(
                                        "INSERT INTO monitored_customer (reference, name, request,"
                                                + " added_at, added_by, last_screened_at)"
                                                + " VALUES (?, ?, ?, ?, ?, ?)"
                                                + " ON CONFLICT (reference) DO UPDATE SET"
                                                + " name = EXCLUDED.name,"
                                                + " request = EXCLUDED.request",
                                        s.reference(),
                                        String.valueOf(s.request().get("name")),
                                        json(s.request()),
                                        at,
                                        s.actor(),
                                        at);
                            }
                            List<String> locked =
                                    jdbc.queryForList(
                                            "SELECT reference FROM monitored_customer"
                                                    + " WHERE reference = ? FOR UPDATE",
                                            String.class,
                                            s.reference());
                            if (locked.isEmpty()) {
                                return List.<MonitoringEvent>of();
                            }
                            List<HitChanges.Change> changes =
                                    HitChanges.between(hits(s.reference()), s.found());
                            List<MonitoringEvent> logged = new ArrayList<>(changes.size());
                            for (HitChanges.Change c : changes) {
                                boolean cleared =
                                        !"REMOVED".equals(c.change())
                                                && s.cleared()
                                                        .contains(c.list() + "/" + c.entityId());
                                Long id =
                                        jdbc.queryForObject(
                                                "INSERT INTO monitoring_event (at, run_id, cause,"
                                                        + " reference, change, list_source,"
                                                        + " entity_id, name, score, previous_score,"
                                                        + " dataset_version, audit_id, cleared)"
                                                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                                                        + " ?, ?, ?)"
                                                        + " RETURNING id",
                                                Long.class,
                                                at,
                                                s.runId(),
                                                s.cause(),
                                                s.reference(),
                                                c.change(),
                                                c.list(),
                                                c.entityId(),
                                                c.name(),
                                                c.score(),
                                                c.previousScore(),
                                                s.datasetVersion(),
                                                s.auditId(),
                                                cleared);
                                logged.add(
                                        new MonitoringEvent(
                                                id,
                                                s.at().truncatedTo(ChronoUnit.MICROS),
                                                s.runId(),
                                                s.cause(),
                                                s.reference(),
                                                c.change(),
                                                c.list(),
                                                c.entityId(),
                                                c.name(),
                                                c.score(),
                                                c.previousScore(),
                                                s.datasetVersion(),
                                                s.auditId(),
                                                cleared));
                            }
                            replaceHits(s, at);
                            jdbc.update(
                                    "UPDATE monitored_customer SET last_screened_at = ?,"
                                            + " last_dataset_version = ?, last_audit_id = ?"
                                            + " WHERE reference = ?",
                                    at,
                                    s.datasetVersion(),
                                    s.auditId(),
                                    s.reference());
                            return logged;
                        });
        return events == null ? List.of() : events;
    }

    private void replaceHits(Screened s, Timestamp at) {
        List<Object[]> keep = new ArrayList<>();
        for (HitChanges.Found f : s.found()) {
            keep.add(
                    new Object[] {
                        s.reference(),
                        f.list(),
                        f.entityId(),
                        f.name(),
                        f.score(),
                        f.recordDigest(),
                        at,
                        s.datasetVersion()
                    });
        }
        List<String> keys = s.found().stream().map(HitChanges.Found::key).toList();
        jdbc.update(
                "DELETE FROM monitoring_hit WHERE reference = ?"
                        + " AND NOT (list_source || '/' || entity_id = ANY (?))",
                ps -> {
                    ps.setString(1, s.reference());
                    ps.setArray(2, ps.getConnection().createArrayOf("text", keys.toArray()));
                });
        jdbc.batchUpdate(
                "INSERT INTO monitoring_hit (reference, list_source, entity_id, name, score,"
                        + " record_digest, first_seen_at, first_dataset_version)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT (reference, list_source, entity_id) DO UPDATE SET"
                        + " name = EXCLUDED.name, score = EXCLUDED.score,"
                        + " record_digest = EXCLUDED.record_digest",
                keep);
    }

    /**
     * Lists logged changes, oldest first.
     *
     * @param reference only this customer's changes, or {@code null} for all
     * @param afterId only changes after this position, for paging, or {@code null}
     * @param limit how many at most
     * @return the changes
     */
    public List<MonitoringEvent> events(String reference, Long afterId, int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql =
                new StringBuilder("SELECT " + EVENT_COLUMNS + " FROM monitoring_event WHERE TRUE");
        if (reference != null) {
            sql.append(" AND reference = ?");
            args.add(reference);
        }
        if (afterId != null) {
            sql.append(" AND id > ?");
            args.add(afterId);
        }
        sql.append(" ORDER BY id LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), (rs, i) -> event(rs), args.toArray());
    }

    private MonitoredCustomer customer(ResultSet rs) throws SQLException {
        Map<String, Object> request;
        try {
            request = objectMapper.readValue(rs.getString("request"), REQUEST);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(
                    "Stored monitoring request cannot be read: " + rs.getString("reference"), e);
        }
        return new MonitoredCustomer(
                rs.getString("reference"),
                request,
                instant(rs, "added_at"),
                rs.getString("added_by"),
                instant(rs, "last_screened_at"),
                rs.getString("last_dataset_version"),
                rs.getObject("last_audit_id", UUID.class));
    }

    private static MonitoringEvent event(ResultSet rs) throws SQLException {
        return new MonitoringEvent(
                rs.getLong("id"),
                instant(rs, "at"),
                rs.getObject("run_id", UUID.class),
                rs.getString("cause"),
                rs.getString("reference"),
                rs.getString("change"),
                rs.getString("list_source"),
                rs.getString("entity_id"),
                rs.getString("name"),
                (Double) rs.getObject("score"),
                (Double) rs.getObject("previous_score"),
                rs.getString("dataset_version"),
                rs.getObject("audit_id", UUID.class),
                rs.getBoolean("cleared"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private String json(Map<String, Object> request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Request cannot be stored", e);
        }
    }
}
