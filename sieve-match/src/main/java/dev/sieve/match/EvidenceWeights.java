package dev.sieve.match;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The weights {@link EvidenceScorer} uses to weigh facts beyond the name, under a name that is
 * recorded with every screening so a result can be traced to the weights that produced it.
 *
 * <p>An agreement weight is the share of the gap to 1.0 that a matching fact closes ({@code s + (1
 * - s) * w}); a penalty is the share of the score that a contradicting fact removes ({@code s * (1
 * - p)}). All values lie between 0 and 1.
 *
 * @param name the name of this set of weights, recorded as part of the algorithm version; {@code
 *     standard} for the built-in values
 * @param dobExact a full date of birth that agrees
 * @param dobYear a birth year that agrees, or a date that agrees with a year-only record
 * @param dobNear a date one year off, or with day and month swapped
 * @param identifier an identifier that agrees
 * @param country a country that agrees
 * @param placeOfBirth a place of birth that agrees
 * @param address an address that agrees in every word
 * @param addressPartial an address that agrees in some words
 * @param gender a gender that agrees
 * @param dobMismatch penalty for a date of birth that disagrees
 * @param identifierMismatch penalty for identifiers that all disagree
 * @param countryMismatch penalty for a country that disagrees
 * @param placeOfBirthMismatch penalty for a place of birth that disagrees
 * @param addressMismatch penalty for an address that disagrees
 * @param genderMismatch penalty for a gender that disagrees
 * @param minNameScore the lowest name score that facts beyond the name can lift to a match
 * @param identifierAlone the score a record gets when an identifier given in the request matches
 *     one of its identifiers exactly, whatever its name score
 */
public record EvidenceWeights(
        String name,
        double dobExact,
        double dobYear,
        double dobNear,
        double identifier,
        double country,
        double placeOfBirth,
        double address,
        double addressPartial,
        double gender,
        double dobMismatch,
        double identifierMismatch,
        double countryMismatch,
        double placeOfBirthMismatch,
        double addressMismatch,
        double genderMismatch,
        double minNameScore,
        double identifierAlone) {

    /** The name of the built-in weights. */
    public static final String STANDARD_NAME = "standard";

    private static final EvidenceWeights STANDARD =
            new EvidenceWeights(
                    STANDARD_NAME,
                    0.40,
                    0.25,
                    0.10,
                    0.60,
                    0.15,
                    0.15,
                    0.15,
                    0.05,
                    0.05,
                    0.30,
                    0.05,
                    0.15,
                    0.05,
                    0.05,
                    0.25,
                    0.70,
                    0.95);

    /**
     * Compact constructor with validation.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or a weight is outside [0, 1]
     */
    public EvidenceWeights {
        Objects.requireNonNull(name, "name must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        name = name.strip();
        asMap(
                        dobExact,
                        dobYear,
                        dobNear,
                        identifier,
                        country,
                        placeOfBirth,
                        address,
                        addressPartial,
                        gender,
                        dobMismatch,
                        identifierMismatch,
                        countryMismatch,
                        placeOfBirthMismatch,
                        addressMismatch,
                        genderMismatch,
                        minNameScore,
                        identifierAlone)
                .forEach(
                        (key, value) -> {
                            if (!(value >= 0.0 && value <= 1.0)) {
                                throw new IllegalArgumentException(
                                        "Weight " + key + " must be between 0.0 and 1.0");
                            }
                        });
    }

    /**
     * The built-in weights, tuned on the real lists and mirrored in the dashboard's client-side
     * search ({@code dashboard/src/data/evidence.ts}).
     *
     * @return the standard weights
     */
    public static EvidenceWeights standard() {
        return STANDARD;
    }

    /**
     * Whether these are the built-in weights under their own name.
     *
     * @return {@code true} for {@link #standard()}
     */
    public boolean isStandard() {
        return equals(STANDARD);
    }

    /**
     * The weights as a map from weight name (for example {@code dobExact}) to value, in name order.
     *
     * @return the weights, without {@link #name()}
     */
    public Map<String, Double> values() {
        return asMap(
                dobExact,
                dobYear,
                dobNear,
                identifier,
                country,
                placeOfBirth,
                address,
                addressPartial,
                gender,
                dobMismatch,
                identifierMismatch,
                countryMismatch,
                placeOfBirthMismatch,
                addressMismatch,
                genderMismatch,
                minNameScore,
                identifierAlone);
    }

    /**
     * Builds weights from the standard ones, replacing those given in {@code overrides}. Keys are
     * the record's component names (for example {@code dobExact}, {@code countryMismatch}); case
     * and the separators {@code -} and {@code _} are ignored, so {@code dob-exact} works too.
     *
     * @param name the name for the resulting weights
     * @param overrides weight name to value; may be empty
     * @return the weights
     * @throws IllegalArgumentException if a key names no weight or a value is outside [0, 1]
     */
    public static EvidenceWeights of(String name, Map<String, ? extends Number> overrides) {
        Objects.requireNonNull(overrides, "overrides must not be null");
        Map<String, Double> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        merged.putAll(STANDARD.values());
        overrides.forEach(
                (key, value) -> {
                    String canonical = canonicalKey(key);
                    if (!merged.containsKey(canonical)) {
                        throw new IllegalArgumentException(
                                "Unknown evidence weight '" + key + "'; known: " + merged.keySet());
                    }
                    Objects.requireNonNull(value, "weight " + key + " must not be null");
                    merged.put(canonical, value.doubleValue());
                });
        return new EvidenceWeights(
                name,
                merged.get("dobExact"),
                merged.get("dobYear"),
                merged.get("dobNear"),
                merged.get("identifier"),
                merged.get("country"),
                merged.get("placeOfBirth"),
                merged.get("address"),
                merged.get("addressPartial"),
                merged.get("gender"),
                merged.get("dobMismatch"),
                merged.get("identifierMismatch"),
                merged.get("countryMismatch"),
                merged.get("placeOfBirthMismatch"),
                merged.get("addressMismatch"),
                merged.get("genderMismatch"),
                merged.get("minNameScore"),
                merged.get("identifierAlone"));
    }

    /**
     * Parses weights written as {@code name=strict, dob-exact=0.5, country-mismatch=0.2}: the
     * optional {@code name} entry names the set, every other entry replaces one standard weight.
     *
     * @param spec the weights; blank for the standard ones
     * @return the weights
     * @throws IllegalArgumentException if an entry is malformed or names no weight
     */
    public static EvidenceWeights parse(String spec) {
        if (spec == null || spec.isBlank()) {
            return STANDARD;
        }
        String name = "custom";
        Map<String, Double> overrides = new TreeMap<>();
        for (String entry : spec.split("[,;]")) {
            if (entry.isBlank()) {
                continue;
            }
            int eq = entry.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException(
                        "Expected key=value in evidence weights: " + entry);
            }
            String key = entry.substring(0, eq).strip();
            String value = entry.substring(eq + 1).strip();
            if (key.equalsIgnoreCase("name")) {
                name = value;
            } else {
                try {
                    overrides.put(key, Double.parseDouble(value));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "Evidence weight " + key + " is not a number: " + value, e);
                }
            }
        }
        return of(name, overrides);
    }

    private static String canonicalKey(String key) {
        String stripped = key.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
        for (String known : STANDARD.values().keySet()) {
            if (known.toLowerCase(Locale.ROOT).equals(stripped)) {
                return known;
            }
        }
        return key;
    }

    private static Map<String, Double> asMap(
            double dobExact,
            double dobYear,
            double dobNear,
            double identifier,
            double country,
            double placeOfBirth,
            double address,
            double addressPartial,
            double gender,
            double dobMismatch,
            double identifierMismatch,
            double countryMismatch,
            double placeOfBirthMismatch,
            double addressMismatch,
            double genderMismatch,
            double minNameScore,
            double identifierAlone) {
        Map<String, Double> map = new TreeMap<>();
        map.put("dobExact", dobExact);
        map.put("dobYear", dobYear);
        map.put("dobNear", dobNear);
        map.put("identifier", identifier);
        map.put("country", country);
        map.put("placeOfBirth", placeOfBirth);
        map.put("address", address);
        map.put("addressPartial", addressPartial);
        map.put("gender", gender);
        map.put("dobMismatch", dobMismatch);
        map.put("identifierMismatch", identifierMismatch);
        map.put("countryMismatch", countryMismatch);
        map.put("placeOfBirthMismatch", placeOfBirthMismatch);
        map.put("addressMismatch", addressMismatch);
        map.put("genderMismatch", genderMismatch);
        map.put("minNameScore", minNameScore);
        map.put("identifierAlone", identifierAlone);
        return map;
    }
}
