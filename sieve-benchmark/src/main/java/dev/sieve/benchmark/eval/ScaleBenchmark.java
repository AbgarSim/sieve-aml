package dev.sieve.benchmark.eval;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Candidate search at scale (roadmap 2.8): builds an index of generated names far larger than the
 * real lists, screens it, and checks memory and latency against a stated budget.
 *
 * <p>Names are generated from the bundled given names and surnames plus syllable-built surnames, so
 * their letter patterns spread over the n-gram index the way real names do rather than piling into
 * a few buckets. A third of the records carry one alias. Half of the queries are spelling variants
 * of indexed names, half are names that were never indexed.
 *
 * <p>Usage: {@code java -jar sieve-benchmark.jar scale [--names 1000000,2000000] [--queries 400]
 * [--budget-p99-ms 1000] [--budget-heap-mb 4096] [--seed 1]}. Exits with status 1 when a size goes
 * over budget, so the run fails visibly.
 */
public final class ScaleBenchmark {

    /** Default budget: the slowest 1% of single-thread screenings, in milliseconds. */
    public static final long DEFAULT_BUDGET_P99_MS = 1_000;

    /** Default budget: heap held by the index and its search structures, in megabytes. */
    public static final long DEFAULT_BUDGET_HEAP_MB = 4_096;

    private static final String[] SYLLABLES = {
        "ba", "ber", "da", "dor", "el", "fa", "gan", "go", "ha", "hin", "ib", "ja", "kar", "ko",
        "la", "lev", "ma", "mir", "na", "nov", "o", "pa", "pol", "ra", "rin", "sa", "sen", "ta",
        "tor", "u", "va", "vich", "wa", "yan", "za", "zer", "chen", "shan", "tsu", "kov", "ski",
        "ev", "ul", "am", "is", "et", "ov", "ian", "uk", "berg"
    };

    private final int[] sizes;
    private final int queries;
    private final long budgetP99Ms;
    private final long budgetHeapMb;
    private final long seed;

    /** One measured size. */
    record Measurement(
            int records,
            int names,
            long buildMs,
            long heapMb,
            double meanMs,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs,
            boolean withinBudget) {}

    ScaleBenchmark(int[] sizes, int queries, long budgetP99Ms, long budgetHeapMb, long seed) {
        this.sizes = sizes.clone();
        this.queries = queries;
        this.budgetP99Ms = budgetP99Ms;
        this.budgetHeapMb = budgetHeapMb;
        this.seed = seed;
    }

    /**
     * Parses command line options.
     *
     * @param args the options after {@code scale}
     * @return the benchmark
     */
    public static ScaleBenchmark fromArgs(String[] args) {
        int[] sizes = {1_000_000, 2_000_000};
        int queries = 400;
        long p99 = DEFAULT_BUDGET_P99_MS;
        long heap = DEFAULT_BUDGET_HEAP_MB;
        long seed = 1;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--names" ->
                        sizes =
                                Arrays.stream(args[++i].split(","))
                                        .map(String::strip)
                                        .mapToInt(Integer::parseInt)
                                        .toArray();
                case "--queries" -> queries = Integer.parseInt(args[++i]);
                case "--budget-p99-ms" -> p99 = Long.parseLong(args[++i]);
                case "--budget-heap-mb" -> heap = Long.parseLong(args[++i]);
                case "--seed" -> seed = Long.parseLong(args[++i]);
                default -> throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }
        return new ScaleBenchmark(sizes, queries, p99, heap, seed);
    }

    /**
     * Runs every size, prints a Markdown report and returns whether all sizes stayed in budget.
     *
     * @return {@code true} when every size is within budget
     */
    public boolean run() {
        Runtime rt = Runtime.getRuntime();
        System.out.println("## Candidate search at scale");
        System.out.println();
        System.out.printf(
                Locale.ROOT,
                "%d CPUs, max heap %d MB, Java %s. Budget: p99 at most %d ms single thread, index"
                        + " heap at most %d MB.%n%n",
                rt.availableProcessors(),
                rt.maxMemory() / (1024 * 1024),
                System.getProperty("java.version"),
                budgetP99Ms,
                budgetHeapMb);
        System.out.println(
                "| Names | Records | Build | Heap | Mean | p50 | p95 | p99 | Max | Budget |");
        System.out.println(
                "| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |");
        boolean ok = true;
        for (int size : sizes) {
            Measurement m = measure(size);
            ok &= m.withinBudget();
            System.out.printf(
                    Locale.ROOT,
                    "| %,d | %,d | %.1f s | %,d MB | %.1f ms | %.1f ms | %.1f ms | %.1f ms | %.1f ms"
                            + " | %s |%n",
                    m.names(),
                    m.records(),
                    m.buildMs() / 1000.0,
                    m.heapMb(),
                    m.meanMs(),
                    m.p50Ms(),
                    m.p95Ms(),
                    m.p99Ms(),
                    m.maxMs(),
                    m.withinBudget() ? "within" : "**over**");
            System.out.flush();
        }
        System.out.println();
        return ok;
    }

    Measurement measure(int targetNames) {
        NamesSource names = new NamesSource(NameSamples.bundled(), new Random(seed));
        long heapBefore = usedHeapAfterGc();
        long started = System.nanoTime();
        List<SanctionedEntity> entities = new ArrayList<>(targetNames);
        List<String> indexed = new ArrayList<>(targetNames);
        int nameCount = 0;
        int id = 0;
        while (nameCount < targetNames) {
            String primary = names.next();
            String alias = nameCount % 3 == 0 && nameCount + 1 < targetNames ? names.next() : null;
            entities.add(entity("scale-" + id++, primary, alias));
            indexed.add(primary);
            nameCount += alias == null ? 1 : 2;
        }
        EntityIndex index = new InMemoryEntityIndex();
        index.addAll(entities);
        entities = null;
        MatchEngine engine = engine();
        // The first screening builds the n-gram and phonetic structures; count it as build time
        engine.screen(ScreeningRequest.of("Warm Up", 0.8), index);
        long buildMs = (System.nanoTime() - started) / 1_000_000;
        long heapMb = (usedHeapAfterGc() - heapBefore) / (1024 * 1024);

        Random random = new Random(seed + 1);
        List<String> queryNames = new ArrayList<>(queries);
        NamesSource fresh = new NamesSource(NameSamples.bundled(), new Random(seed + 2));
        Perturbations.Change[] changes = Perturbations.Change.values();
        while (queryNames.size() < queries) {
            if (queryNames.size() % 2 == 0) {
                String original = indexed.get(random.nextInt(indexed.size()));
                String varied =
                        Perturbations.apply(
                                original, changes[random.nextInt(changes.length)], random);
                queryNames.add(varied == null ? original : varied);
            } else {
                queryNames.add(fresh.next());
            }
        }
        for (int i = 0; i < Math.min(20, queryNames.size()); i++) {
            engine.screen(ScreeningRequest.of(queryNames.get(i), 0.8), index);
        }
        double[] ms = new double[queryNames.size()];
        for (int i = 0; i < queryNames.size(); i++) {
            long t = System.nanoTime();
            engine.screen(ScreeningRequest.of(queryNames.get(i), 0.8), index);
            ms[i] = (System.nanoTime() - t) / 1e6;
        }
        Arrays.sort(ms);
        double mean = Arrays.stream(ms).average().orElse(0);
        double p99 = percentile(ms, 0.99);
        return new Measurement(
                index.size(),
                nameCount,
                buildMs,
                heapMb,
                mean,
                percentile(ms, 0.50),
                percentile(ms, 0.95),
                p99,
                ms[ms.length - 1],
                p99 <= budgetP99Ms && heapMb <= budgetHeapMb);
    }

    private static MatchEngine engine() {
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        return new CompositeMatchEngine(
                List.of(
                        new ExactMatchEngine(cache, ngrams),
                        new FuzzyMatchEngine(cache, ngrams),
                        new PhoneticMatchEngine(cache, ngrams),
                        new TokenMatchEngine(cache, ngrams)));
    }

    private static double percentile(double[] sorted, double p) {
        int i = (int) Math.ceil(p * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
    }

    private static long usedHeapAfterGc() {
        Runtime rt = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return rt.totalMemory() - rt.freeMemory();
    }

    private static SanctionedEntity entity(String id, String primary, String alias) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                name(primary, NameType.PRIMARY),
                alias == null ? null : List.of(name(alias, NameType.AKA)),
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

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    /** Generates person names: bundled given names with bundled or syllable-built surnames. */
    static final class NamesSource {
        private final NameSamples samples;
        private final Random random;

        NamesSource(NameSamples samples, Random random) {
            this.samples = samples;
            this.random = random;
        }

        String next() {
            String person = samples.person(random);
            if (random.nextInt(4) == 0) {
                return person;
            }
            int space = person.lastIndexOf(' ');
            return person.substring(0, space + 1) + surname();
        }

        private String surname() {
            int parts = 2 + random.nextInt(2);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts; i++) {
                sb.append(SYLLABLES[random.nextInt(SYLLABLES.length)]);
            }
            sb.setCharAt(0, Character.toUpperCase(sb.charAt(0)));
            return sb.toString();
        }
    }
}
