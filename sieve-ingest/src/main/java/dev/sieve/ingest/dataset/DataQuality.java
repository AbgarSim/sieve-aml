package dev.sieve.ingest.dataset;

import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Checks the records of one list for problems that make screening less reliable (roadmap 4.5):
 * records without a usable name, ids used twice, impossible dates of birth and country values that
 * cannot be resolved to a country. Each check has a limit on the share of failing values; a list
 * passes when every check is within its limit.
 */
public final class DataQuality {

    /** Dates of birth before this are taken as data errors. */
    static final LocalDate EARLIEST_BIRTH = LocalDate.of(1880, 1, 1);

    private static final int EXAMPLES = 5;

    private final Limits limits;
    private final CountryNormalizer countries;
    private final Clock clock;

    /**
     * The highest share of failing values each check accepts.
     *
     * @param unusableName records whose primary name is blank or has no letter
     * @param badBirthDate dates of birth in the future or before 1880, out of all dates of birth
     * @param unresolvedCountry country values that resolve to no country, out of all country values
     */
    public record Limits(double unusableName, double badBirthDate, double unresolvedCountry) {

        /**
         * The limits Sieve uses unless configured otherwise: 1% for names and dates, 5% for
         * countries, since lists write some places as regions or old country names.
         *
         * @return the limits
         */
        public static Limits standard() {
            return new Limits(0.01, 0.01, 0.05);
        }
    }

    /** Creates a checker with the standard limits. */
    public DataQuality() {
        this(Limits.standard(), CountryNormalizer.standard(), Clock.systemUTC());
    }

    /**
     * Creates a checker.
     *
     * @param limits the limits
     * @param countries resolves country values
     * @param clock tells today's date, for future dates of birth
     */
    public DataQuality(Limits limits, CountryNormalizer countries, Clock clock) {
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
        this.countries = Objects.requireNonNull(countries, "countries must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Checks one list.
     *
     * @param source the list
     * @param version the dataset version, 0 if none
     * @param records the list's records
     * @return the report
     */
    public QualityReport check(
            ListSource source, long version, Collection<SanctionedEntity> records) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Counter names = new Counter();
        Counter ids = new Counter();
        Counter births = new Counter();
        Counter places = new Counter();
        Set<String> seen = new HashSet<>();
        int individuals = 0;
        int withBirth = 0;
        int withCountry = 0;
        int withIdentifier = 0;
        int withAlias = 0;
        for (SanctionedEntity e : records) {
            names.total++;
            String name = e.primaryName() == null ? null : e.primaryName().fullName();
            if (!hasLetter(name)) {
                names.fail(e.id());
            }
            ids.total++;
            if (!seen.add(e.id())) {
                ids.fail(e.id());
            }
            for (LocalDate dob : e.datesOfBirth()) {
                births.total++;
                if (dob.isAfter(today) || dob.isBefore(EARLIEST_BIRTH)) {
                    births.fail(e.id() + ": " + dob);
                }
            }
            boolean anyCountry = false;
            for (String value : countryValues(e)) {
                places.total++;
                anyCountry = true;
                if (!resolves(value)) {
                    places.fail(value);
                }
            }
            if (e.entityType() == EntityType.INDIVIDUAL) {
                individuals++;
                if (!e.datesOfBirth().isEmpty()) {
                    withBirth++;
                }
            }
            if (anyCountry) {
                withCountry++;
            }
            if (!e.identifiers().isEmpty()) {
                withIdentifier++;
            }
            if (!e.aliases().isEmpty()) {
                withAlias++;
            }
        }

        List<QualityReport.Check> checks = new ArrayList<>();
        checks.add(
                new QualityReport.Check(
                        "records",
                        "The list holds at least one record",
                        records.isEmpty() ? 1 : 0,
                        1,
                        records.isEmpty() ? 1.0 : 0.0,
                        0.0,
                        !records.isEmpty(),
                        List.of()));
        checks.add(
                names.check(
                        "unusable-name",
                        "Primary name is blank or has no letter",
                        limits.unusableName()));
        checks.add(ids.check("duplicate-id", "Record id used by more than one record", 0.0));
        checks.add(
                births.check(
                        "bad-birth-date",
                        "Date of birth in the future or before " + EARLIEST_BIRTH,
                        limits.badBirthDate()));
        checks.add(
                places.check(
                        "unresolved-country",
                        "Nationality, citizenship or address country that resolves to no country",
                        limits.unresolvedCountry()));

        Map<String, Double> completeness = new LinkedHashMap<>();
        int n = records.size();
        completeness.put("dateOfBirth", share(withBirth, individuals));
        completeness.put("country", share(withCountry, n));
        completeness.put("identifier", share(withIdentifier, n));
        completeness.put("alias", share(withAlias, n));

        boolean passed = checks.stream().allMatch(QualityReport.Check::passed);
        return new QualityReport(
                source, version, Instant.now(clock), n, passed, checks, completeness);
    }

    private boolean resolves(String value) {
        if (countries.toIso2(value).isPresent()) {
            return true;
        }
        List<String> parts = countries.split(value);
        return parts.size() > 1 && parts.stream().allMatch(p -> countries.toIso2(p).isPresent());
    }

    private static List<String> countryValues(SanctionedEntity e) {
        List<String> values = new ArrayList<>();
        addAll(values, e.nationalities());
        addAll(values, e.citizenships());
        for (Address a : e.addresses()) {
            if (a != null && a.country() != null && !a.country().isBlank()) {
                values.add(a.country());
            }
        }
        return values;
    }

    private static void addAll(List<String> into, List<String> values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                into.add(v);
            }
        }
    }

    private static boolean hasLetter(String name) {
        if (name == null) {
            return false;
        }
        return name.codePoints().anyMatch(Character::isLetter);
    }

    private static double share(int count, int total) {
        return total == 0 ? 0.0 : Math.round(count * 10_000.0 / total) / 10_000.0;
    }

    /** Counts failures and keeps the first distinct examples. */
    private static final class Counter {
        int total;
        int count;
        final Set<String> examples = new LinkedHashSet<>();

        void fail(String example) {
            count++;
            if (examples.size() < EXAMPLES) {
                examples.add(example);
            }
        }

        QualityReport.Check check(String name, String description, double limit) {
            double share = share(count, total);
            boolean passed = total == 0 || (double) count / total <= limit;
            return new QualityReport.Check(
                    name, description, count, total, share, limit, passed, List.copyOf(examples));
        }
    }
}
