package dev.sieve.ingest.interpol;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Splits the red notices into queries the API answers in full.
 *
 * <p>One query returns at most {@link InterpolRedNoticesProvider#MAX_RESULTS} notices. A query
 * whose {@code total} is larger is split along the next dimension: nationality, then sex, then a
 * single year of age. A second pass splits by sex and then age without a nationality, so that
 * notices with no nationality are reached too. A notice with neither a nationality nor a date of
 * birth, in a sex group too large to answer, can still be missed; the log gives the count read
 * against the total INTERPOL reports.
 */
final class RedNoticeQueries {

    /** Runs one query against the API. */
    @FunctionalInterface
    interface Api {
        JsonNode get(Map<String, String> query) throws IOException, InterruptedException;
    }

    private static final Logger log = LoggerFactory.getLogger(RedNoticeQueries.class);
    private static final List<String> SEXES = List.of("M", "F", "U");
    private static final int MAX_AGE = 120;

    /** Queries allowed to fail before the whole fetch is given up. */
    private static final double MAX_FAILED_SHARE = 0.1;

    private final Api api;
    private final List<String> countries;
    private final Map<String, JsonNode> notices = new LinkedHashMap<>();
    private int queries;
    private int failed;
    private int reportedTotal;

    RedNoticeQueries(Api api, String[] countries) {
        this.api = Objects.requireNonNull(api, "api");
        this.countries = List.of(countries);
    }

    /**
     * Runs every query needed.
     *
     * @return the notices read, once each
     * @throws IOException if the first query or too many others fail
     */
    List<JsonNode> run() throws IOException, InterruptedException {
        JsonNode first = api.get(Map.of());
        queries++;
        reportedTotal = first.path("total").asInt(0);
        add(first);
        if (reportedTotal <= InterpolRedNoticesProvider.MAX_RESULTS) {
            return List.copyOf(notices.values());
        }
        for (String country : countries) {
            split(InterpolRedNoticesProvider.query("nationality", country), Step.NATIONALITY);
        }
        for (String sex : SEXES) {
            split(InterpolRedNoticesProvider.query("sexId", sex), Step.SEX);
        }
        if (failed > queries * MAX_FAILED_SHARE) {
            throw new IOException("INTERPOL refused " + failed + " of " + queries + " queries");
        }
        if (notices.size() < reportedTotal) {
            log.warn(
                    "Fewer INTERPOL notices read than reported [read={}, total={}]",
                    notices.size(),
                    reportedTotal);
        }
        return List.copyOf(notices.values());
    }

    int queriesRun() {
        return queries;
    }

    int reportedTotal() {
        return reportedTotal;
    }

    private enum Step {
        NATIONALITY,
        SEX,
        AGE
    }

    /** Reads a query and, if it has more notices than one answer holds, its narrower parts. */
    private void split(Map<String, String> query, Step step)
            throws IOException, InterruptedException {
        int total = read(query);
        if (total <= InterpolRedNoticesProvider.MAX_RESULTS) {
            return;
        }
        switch (step) {
            case NATIONALITY -> {
                for (String sex : SEXES) {
                    split(with(query, "sexId", sex), Step.SEX);
                }
            }
            case SEX -> {
                for (int age = 0; age <= MAX_AGE; age++) {
                    Map<String, String> narrower = with(query, "ageMin", Integer.toString(age));
                    narrower.put("ageMax", Integer.toString(age));
                    split(narrower, Step.AGE);
                }
            }
            case AGE ->
                    log.warn("INTERPOL query still too large [query={}, total={}]", query, total);
        }
    }

    private int read(Map<String, String> query) throws InterruptedException {
        queries++;
        try {
            JsonNode answer = api.get(query);
            add(answer);
            return answer.path("total").asInt(0);
        } catch (IOException e) {
            failed++;
            log.warn("INTERPOL query failed [query={}, error={}]", query, e.getMessage());
            return 0;
        }
    }

    private void add(JsonNode answer) {
        for (JsonNode notice : answer.path("_embedded").path("notices")) {
            String id = InterpolRedNoticesProvider.text(notice, "entity_id");
            if (id != null) {
                notices.putIfAbsent(id, notice);
            }
        }
    }

    private static Map<String, String> with(Map<String, String> query, String key, String value) {
        Map<String, String> narrower = new LinkedHashMap<>(query);
        narrower.put(key, value);
        return narrower;
    }
}
