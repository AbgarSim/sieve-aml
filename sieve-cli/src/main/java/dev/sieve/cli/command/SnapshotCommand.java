package dev.sieve.cli.command;

import dev.sieve.cli.snapshot.CarryOver;
import dev.sieve.cli.snapshot.EnforcementStep;
import dev.sieve.cli.snapshot.FetchedSource;
import dev.sieve.cli.snapshot.NewsStep;
import dev.sieve.cli.snapshot.OwnersStep;
import dev.sieve.cli.snapshot.SnapshotFetcher;
import dev.sieve.cli.snapshot.SnapshotWriter;
import dev.sieve.cli.snapshot.VesselTypes;
import dev.sieve.cli.snapshot.WikidataStep;
import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.stats.DatasetStats;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.ProviderRegistry;
import dev.sieve.ingest.enforcement.EnforcementFeed;
import dev.sieve.ingest.enforcement.RegulatorNotices;
import dev.sieve.ingest.media.GdeltBreachNews;
import dev.sieve.ingest.media.GdeltGkgFeed;
import dev.sieve.ingest.ukpsc.UkPscLinkedProvider;
import dev.sieve.ingest.wikidata.WikidataLinks;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.media.NewsMentionIndex;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
        name = "snapshot",
        mixinStandardHelpOptions = true,
        description = {
            "Fetch all lists and write dashboard data: aggregate JSON, entity shards and a search"
                    + " index, with the records of one entity matched across lists.",
            "Exit code 0 when at least one list loaded, 2 when none did."
        })
public class SnapshotCommand implements Callable<Integer> {

    private static final String NSDC_KEY_ENV = "SIEVE_NSDC_API_KEY";

    @Option(
            names = {"-o", "--out"},
            defaultValue = "snapshot",
            description = "Output directory (default: ${DEFAULT-VALUE})")
    private Path out;

    @Option(
            names = {"-s", "--source"},
            split = ",",
            description = "Only fetch these lists, e.g. OFAC_SDN,UN_CONSOLIDATED (default: all)")
    private List<String> sources = List.of();

    @Option(
            names = "--shard-size",
            defaultValue = "500",
            description = "Entity records per shard file (default: ${DEFAULT-VALUE})")
    private int shardSize;

    @Option(
            names = "--no-wikidata",
            description =
                    "Skip looking up pictures and Wikipedia articles on Wikidata for records it"
                            + " knows by LEI, IMO number, BIC or ISIN")
    private boolean noWikidata;

    @Option(
            names = "--no-news",
            description =
                    "Skip reading the last day of GDELT news files for adverse mentions of"
                            + " published names (news.json)")
    private boolean noNews;

    @Option(
            names = "--no-enforcement",
            description =
                    "Skip fetching published sanctions enforcement actions from OFAC, OFSI, FinCEN,"
                            + " the DOJ, HMRC and BIS, regulator notices and news of suspected breaches (enforcement.json)")
    private boolean noEnforcement;

    @Option(
            names = "--carry-over-from",
            description =
                    "The previous snapshot, as a site data URL (https://sieveaml.org/data) or a"
                            + " directory. A list that fails tonight keeps its last copy from there,"
                            + " marked STALE, for up to 14 days")
    private String carryOverFrom;

    @Option(
            names = "--prefetched-from",
            description =
                    "A snapshot of a few lists fetched on another machine shortly before, as a"
                            + " directory or a data URL. A list that fails tonight and loaded there"
                            + " in the last 36 hours is taken from it as loaded")
    private String prefetchedFrom;

    @Override
    public Integer call() throws Exception {
        Set<ListSource> only = EnumSet.noneOf(ListSource.class);
        sources.forEach(s -> only.add(ListSource.fromString(s)));

        String nsdcKey = System.getenv(NSDC_KEY_ENV);
        boolean nsdcKeyMissing = nsdcKey == null || nsdcKey.isBlank();
        List<ListProvider> providers = ProviderRegistry.defaults();
        SnapshotFetcher fetcher =
                new SnapshotFetcher(
                        providers, source -> source == ListSource.UA_NSDC && nsdcKeyMissing);
        List<FetchedSource> fetched = fetcher.fetch(only);
        if (prefetchedFrom != null && !prefetchedFrom.isBlank()) {
            fetched = CarryOver.prefetched(prefetchedFrom).apply(fetched, Instant.now());
        }
        if (!noWikidata) {
            fetched = WikidataStep.addTo(fetched, new WikidataLinks());
        }
        if (carryOverFrom != null && !carryOverFrom.isBlank()) {
            fetched = CarryOver.from(carryOverFrom).apply(fetched, Instant.now());
        }
        fetched = VesselTypes.apply(fetched);

        SnapshotWriter writer =
                new SnapshotWriter(
                        CountryNormalizer.standard(),
                        new SimilarityDeduplicator(),
                        shardSize,
                        Clock.systemUTC());
        DatasetStats stats =
                writer.write(fetched, out, Optional.ofNullable(System.getenv("GITHUB_SHA")));
        writeOwners(providers, fetched);
        if (!noNews) {
            writeNews(fetched);
        }
        if (!noEnforcement) {
            writeEnforcement();
        }

        long loaded =
                fetched.stream().filter(f -> f.status() == FetchedSource.Status.LOADED).count();
        System.out.printf(
                "Snapshot written to %s: %,d entities from %d lists, %d countries%n",
                out.toAbsolutePath(), stats.totalEntities(), loaded, stats.linkedCountries());
        fetched.stream()
                .filter(f -> f.status() != FetchedSource.Status.LOADED)
                .forEach(
                        f ->
                                System.out.printf(
                                        "  %-20s %s%s%s%n",
                                        f.source().name(),
                                        f.status(),
                                        f.staleSince()
                                                .map(t -> " (kept the copy loaded " + t + ")")
                                                .orElse(""),
                                        f.error().map(e -> ": " + e).orElse("")));
        return loaded > 0 ? 0 : 2;
    }

    /** Writes owners.json when tonight's UK company register was read. */
    private void writeOwners(List<ListProvider> providers, List<FetchedSource> fetched) {
        boolean loaded =
                fetched.stream()
                        .anyMatch(
                                f ->
                                        f.source() == ListSource.UK_PSC_LINKED
                                                && f.status() == FetchedSource.Status.LOADED);
        if (!loaded) {
            return;
        }
        try {
            for (ListProvider provider : providers) {
                if (provider instanceof UkPscLinkedProvider psc) {
                    int records =
                            new OwnersStep(Clock.systemUTC()).write(psc.owners(), fetched, out);
                    System.out.printf(
                            "UK company owners written for %,d listed records%n", records);
                }
            }
        } catch (Exception e) {
            System.err.println("UK company owners skipped: " + e.getMessage());
        }
    }

    private void writeEnforcement() {
        try {
            GdeltBreachNews news = new GdeltBreachNews();
            EnforcementStep step =
                    new EnforcementStep(
                            new EnforcementFeed(LocalDate.now(ZoneOffset.UTC).getYear()),
                            noNews ? List::of : () -> news.read(Duration.ofHours(24)),
                            () -> RegulatorNotices.fetch(EnforcementFeed.http()),
                            Clock.systemUTC());
            EnforcementFeed.Result result = step.write(out);
            System.out.printf(
                    "%,d sanctions enforcement actions and %,d news articles of suspected breaches"
                            + " written%n",
                    result.actions().size(), step.newsCount());
            System.out.printf("%,d regulator notices written%n", step.noticeCount());
            step.noticeSources().stream()
                    .filter(s -> s.error().isPresent())
                    .forEach(
                            s ->
                                    System.out.printf(
                                            "  %-6s notices FAILED: %s%n",
                                            s.source(), s.error().get()));
            result.sources().stream()
                    .filter(s -> !s.loaded())
                    .forEach(
                            s ->
                                    System.out.printf(
                                            "  %-6s FAILED: %s%n", s.id(), s.error().orElse("")));
        } catch (Exception e) {
            System.err.println("Enforcement actions skipped: " + e.getMessage());
        }
    }

    private void writeNews(List<FetchedSource> fetched) {
        try {
            NewsMentionIndex index =
                    new NewsMentionIndex(
                            new GdeltGkgFeed(true),
                            "GDELT GKG",
                            Duration.ofHours(24),
                            Duration.ofHours(24),
                            0.92,
                            Clock.systemUTC());
            index.refresh();
            System.out.printf("%,d adverse news articles read%n", index.size());
            int records =
                    new NewsStep(index, Duration.ofDays(2), Clock.systemUTC()).write(fetched, out);
            System.out.printf("News mentions kept for %,d records%n", records);
        } catch (Exception e) {
            System.err.println("News mentions skipped: " + e.getMessage());
        }
    }
}
