package dev.sieve.server.quality;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.ingest.dataset.QualityReport;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/** Data quality reports per dataset version and list, in table {@code dataset_quality}. */
public class QualityStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbc access to the database
     * @param objectMapper writes and reads the reports
     */
    public QualityStore(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * Stores a report, replacing one stored for the same version and list.
     *
     * @param report the report
     */
    public void save(QualityReport report) {
        String json;
        try {
            json = objectMapper.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Quality report cannot be stored", e);
        }
        jdbc.update(
                "INSERT INTO dataset_quality (version, list_source, checked_at, records, passed,"
                        + " report) VALUES (?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT (version, list_source) DO UPDATE SET"
                        + " checked_at = EXCLUDED.checked_at, records = EXCLUDED.records,"
                        + " passed = EXCLUDED.passed, report = EXCLUDED.report",
                report.version(),
                report.source().name(),
                Timestamp.from(report.checkedAt()),
                report.records(),
                report.passed(),
                json);
    }

    /**
     * Whether any report is stored.
     *
     * @return {@code true} when there is at least one
     */
    public boolean isEmpty() {
        return !Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM dataset_quality)", Boolean.class));
    }

    /**
     * Each list's latest report.
     *
     * @return the reports, by list name
     */
    public List<QualityReport> latest() {
        return jdbc.query(
                "SELECT DISTINCT ON (list_source) report FROM dataset_quality"
                        + " ORDER BY list_source, version DESC",
                (rs, i) -> read(rs.getString("report")));
    }

    /**
     * The reports of one dataset version: one per list the version changed.
     *
     * @param version the version number
     * @return the reports, by list name
     */
    public List<QualityReport> forVersion(long version) {
        return jdbc.query(
                "SELECT report FROM dataset_quality WHERE version = ? ORDER BY list_source",
                (rs, i) -> read(rs.getString("report")),
                version);
    }

    private QualityReport read(String json) {
        try {
            return objectMapper.readValue(json, QualityReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored quality report cannot be read", e);
        }
    }
}
