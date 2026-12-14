package dev.sieve.ingest.dataset;

import dev.sieve.core.model.ListSource;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The data quality checks of one list in one dataset version (roadmap 4.5).
 *
 * @param source the list
 * @param version the dataset version checked, 0 before any version was recorded
 * @param checkedAt when the checks ran
 * @param records records the list held
 * @param passed whether every check passed
 * @param checks the checks, each with its count, limit and outcome
 * @param completeness share of records carrying each kind of detail; information only
 */
public record QualityReport(
        ListSource source,
        long version,
        Instant checkedAt,
        int records,
        boolean passed,
        List<Check> checks,
        Map<String, Double> completeness) {

    /** Compact constructor with defensive copies. */
    public QualityReport {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(checkedAt, "checkedAt must not be null");
        checks = List.copyOf(checks);
        completeness = Map.copyOf(completeness);
    }

    /**
     * One check.
     *
     * @param name short name, for example {@code unresolved-country}
     * @param description what it looks for
     * @param count values or records that failed it
     * @param total values or records it looked at
     * @param share {@code count / total}, 0 when nothing was looked at
     * @param limit the highest share that still passes
     * @param passed whether the share is within the limit
     * @param examples up to five failing values or record ids
     */
    public record Check(
            String name,
            String description,
            int count,
            int total,
            double share,
            double limit,
            boolean passed,
            List<String> examples) {

        /** Compact constructor with a defensive copy. */
        public Check {
            examples = List.copyOf(examples);
        }
    }

    /**
     * The checks that failed.
     *
     * @return the failed checks, in order
     */
    public List<Check> failed() {
        return checks.stream().filter(c -> !c.passed()).toList();
    }
}
