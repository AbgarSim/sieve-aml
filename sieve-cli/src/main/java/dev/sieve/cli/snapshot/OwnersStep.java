package dev.sieve.cli.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.ukpsc.PscCompanyOwners;
import dev.sieve.ingest.ukpsc.PscOwner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Writes {@code owners.json}: the owners the UK register of people with significant control names
 * for UK companies that are on a list, keyed by the listed company's snapshot key.
 *
 * <pre>
 * {"formatVersion": 1, "generatedAt": "...",
 *  "records": {"UK_HMT/uk-RUS0001": {"company": "06527449", "owners": [
 *    {"id": "psc-...", "k": "person", "n": "Ivan Petrov", "c": "Cyprus",
 *     "ctl": "75% or more of shares", "sh": 75, "since": "2019-05-01",
 *     "l": "UK_HMT/uk-RUS0002"}]}}}
 * </pre>
 *
 * <p>Owners who are not on a list themselves are shown only on the listed company's page: they are
 * never records of their own, so screening and search never return them. Only the name, the kind of
 * owner, the country, how the owner controls the company and since when are written; the register's
 * month and year of birth, nationality and address are not (docs/personal-data.rst).
 */
public final class OwnersStep {

    private final ObjectMapper mapper =
            new ObjectMapper().disable(SerializationFeature.INDENT_OUTPUT);
    private final Clock clock;

    /**
     * Creates the step.
     *
     * @param clock the clock
     */
    public OwnersStep(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Writes the file for the published listed companies.
     *
     * @param owners the owners the provider found
     * @param fetched the fetched lists, to keep only published records
     * @param outDir the snapshot directory
     * @return the number of listed records with owners written
     * @throws IOException if the file cannot be written
     */
    public int write(List<PscCompanyOwners> owners, List<FetchedSource> fetched, Path outDir)
            throws IOException {
        Set<String> published = new HashSet<>();
        for (FetchedSource source : fetched) {
            for (SanctionedEntity entity : source.entities()) {
                if (SnapshotWriter.isPublic(entity)) {
                    published.add(SnapshotWriter.key(entity));
                }
            }
        }
        Map<String, Object> records = new TreeMap<>();
        for (PscCompanyOwners company : owners) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (PscOwner owner : company.owners()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", owner.id());
                row.put("k", owner.kind());
                putIf(row, "n", owner.name());
                putIf(row, "c", owner.country());
                row.put("ctl", owner.control());
                putIf(row, "sh", owner.share());
                putIf(
                        row,
                        "since",
                        owner.notifiedOn() == null ? null : owner.notifiedOn().toString());
                if (owner.listedRecord() != null && published.contains(owner.listedRecord())) {
                    row.put("l", owner.listedRecord());
                }
                rows.add(row);
            }
            for (String key : company.listedRecords()) {
                if (published.contains(key)) {
                    Map<String, Object> record = new LinkedHashMap<>();
                    record.put("company", company.companyNumber());
                    record.put("owners", rows);
                    records.put(key, record);
                }
            }
        }
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("formatVersion", 1);
        file.put("generatedAt", clock.instant().toString());
        file.put("records", records);
        Files.createDirectories(outDir);
        mapper.writeValue(outDir.resolve("owners.json").toFile(), file);
        return records.size();
    }

    private static void putIf(Map<String, Object> row, String key, Object value) {
        if (value != null) {
            row.put(key, value);
        }
    }
}
