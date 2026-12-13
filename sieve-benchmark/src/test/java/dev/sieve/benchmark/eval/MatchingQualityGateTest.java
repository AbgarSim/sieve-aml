package dev.sieve.benchmark.eval;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.match.PhoneticMatchEngine;
import dev.sieve.match.TokenMatchEngine;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The matching quality gate run in CI (roadmap 2.9): labelled match and non-match pairs, seeded
 * spelling variants and seeded unlisted customer names are screened at the default threshold, and
 * the build fails when recall or precision falls, or false alerts rise, below the recorded baseline
 * in {@code eval/quality-baseline.properties}.
 *
 * <p>Everything is deterministic: the same code gives the same numbers. When a change improves a
 * number, raise the baseline in the same pull request so the gain is kept; the test prints the
 * measured values for that.
 */
class MatchingQualityGateTest {

    private static final double THRESHOLD = 0.80;
    private static final long VARIANT_SEED = 42;
    private static final long CUSTOMER_SEED = 7;
    private static final int VARIANTS = 300;
    private static final int CUSTOMERS = 500;

    private record Pair(boolean match, String category, String listedId, String query) {}

    private static final Map<String, SanctionedEntity> LISTED = new LinkedHashMap<>();
    private static final List<Pair> PAIRS = new ArrayList<>();
    private static EntityIndex index;
    private static MatchEngine engine;
    private static Map<String, Double> measured;

    @BeforeAll
    static void screenEverything() throws IOException {
        readPairs();
        index = new InMemoryEntityIndex();
        index.addAll(LISTED.values());
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        engine =
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(cache, ngrams),
                                new FuzzyMatchEngine(cache, ngrams),
                                new PhoneticMatchEngine(cache, ngrams),
                                new TokenMatchEngine(cache, ngrams)));
        measured = measure();
        System.out.println("Matching quality gate at threshold " + THRESHOLD + ":");
        measured.forEach((k, v) -> System.out.printf(Locale.ROOT, "  %s=%.4f%n", k, v));
    }

    @Test
    void shouldKeepPairRecallAtOrAboveBaseline() {
        assertThat(measured.get("pairs.recall"))
                .as("share of labelled match pairs found")
                .isGreaterThanOrEqualTo(baseline("pairs.recall"));
    }

    @Test
    void shouldKeepPairPrecisionAtOrAboveBaseline() {
        assertThat(measured.get("pairs.precision"))
                .as("share of returned labelled records that are true matches")
                .isGreaterThanOrEqualTo(baseline("pairs.precision"));
    }

    @Test
    void shouldKeepVariantRecallAtOrAboveBaseline() {
        assertThat(measured.get("variants.recall"))
                .as("share of seeded spelling variants that find their record")
                .isGreaterThanOrEqualTo(baseline("variants.recall"));
    }

    @Test
    void shouldKeepUnlistedAlertRateAtOrBelowBaseline() {
        assertThat(measured.get("unlisted.alertRate"))
                .as("share of seeded unlisted customer names that raise an alert")
                .isLessThanOrEqualTo(baseline("unlisted.alertRate"));
    }

    private static Map<String, Double> measure() {
        Map<String, Double> m = new LinkedHashMap<>();
        int matches = 0;
        int found = 0;
        int nonMatches = 0;
        int falseHits = 0;
        for (Pair pair : PAIRS) {
            boolean returned =
                    screen(pair.query()).stream()
                            .anyMatch(r -> r.entity().id().equals(pair.listedId()));
            if (pair.match()) {
                matches++;
                found += returned ? 1 : 0;
            } else {
                nonMatches++;
                falseHits += returned ? 1 : 0;
            }
        }
        m.put("pairs.recall", ratio(found, matches));
        m.put("pairs.falseAlertRate", ratio(falseHits, nonMatches));
        m.put("pairs.precision", ratio(found, found + falseHits));

        List<EvaluationSet.Query> variants =
                EvaluationSet.spellingVariants(LISTED.values(), VARIANTS, new Random(VARIANT_SEED));
        int variantHits = 0;
        for (EvaluationSet.Query q : variants) {
            if (screen(q.name()).stream().anyMatch(r -> r.entity().id().equals(q.expectedId()))) {
                variantHits++;
            }
        }
        m.put("variants.recall", ratio(variantHits, variants.size()));

        List<EvaluationSet.Query> customers =
                EvaluationSet.unlistedCustomers(
                        NameSamples.bundled(), CUSTOMERS, new Random(CUSTOMER_SEED));
        int alerts = 0;
        for (EvaluationSet.Query q : customers) {
            if (!screen(q.name()).isEmpty()) {
                alerts++;
            }
        }
        m.put("unlisted.alertRate", ratio(alerts, customers.size()));
        return m;
    }

    private static List<MatchResult> screen(String name) {
        return engine.screen(ScreeningRequest.of(name, THRESHOLD), index);
    }

    private static double ratio(int part, int whole) {
        return whole == 0 ? 1.0 : (double) part / whole;
    }

    private static double baseline(String key) {
        Properties p = new Properties();
        try (InputStream in = resource("eval/quality-baseline.properties")) {
            p.load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return Double.parseDouble(
                Objects.requireNonNull(p.getProperty(key), "no baseline for " + key));
    }

    private static void readPairs() throws IOException {
        try (BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                resource("eval/labelled-pairs.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] cols = line.split("\t");
                if (cols.length != 5) {
                    throw new IllegalStateException("Expected 5 columns: " + line);
                }
                EntityType type = cols[2].equals("I") ? EntityType.INDIVIDUAL : EntityType.ENTITY;
                SanctionedEntity listed =
                        LISTED.computeIfAbsent(
                                cols[3], name -> entity("eval-" + LISTED.size(), type, name));
                PAIRS.add(new Pair(cols[0].equals("match"), cols[1], listed.id(), cols[4]));
            }
        }
    }

    private static InputStream resource(String name) {
        return Objects.requireNonNull(
                MatchingQualityGateTest.class.getClassLoader().getResourceAsStream(name),
                "missing resource " + name);
    }

    private static SanctionedEntity entity(String id, EntityType type, String name) {
        NameInfo primary =
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        return new SanctionedEntity(
                id,
                type,
                ListSource.OFAC_SDN,
                primary,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH,
                Set.of(RiskTopic.SANCTION),
                null,
                null);
    }
}
