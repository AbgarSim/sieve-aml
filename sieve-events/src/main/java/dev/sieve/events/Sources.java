package dev.sieve.events;

import dev.sieve.ingest.enforcement.BisEnforcementParser;
import dev.sieve.ingest.enforcement.DojSanctionsParser;
import dev.sieve.ingest.enforcement.EnforcementAction;
import dev.sieve.ingest.enforcement.EnforcementFeed;
import dev.sieve.ingest.enforcement.RegulatorNotices;
import dev.sieve.ingest.enforcement.SuspectedBreach;
import dev.sieve.ingest.media.GdeltBreachNews;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The sources the service follows, and how often each is read. */
final class Sources {

    /** Days back a dated notice or release still counts as live. */
    static final int RECENT_DAYS = 2;

    /** GDELT files read at most in one go, when the service catches up after a gap. */
    static final int MAX_GDELT_FILES = 8;

    private Sources() {}

    /** One source the service reads on its own clock. */
    interface Source {
        /** Short name for logs and the status list. */
        String name();

        /** Time between reads. */
        Duration interval();

        /**
         * Reads the source.
         *
         * @param first whether this is the first successful read since the service started
         * @return what the source holds now that counts as live
         * @throws IOException if the source cannot be read
         */
        List<LiveEvent> read(boolean first) throws IOException;
    }

    /** Regulator notices: OFAC recent actions, FinCEN advisories, OFSI on GOV.UK. */
    static Source notices(EnforcementFeed.Fetcher fetcher, Duration interval, Clock clock) {
        return new Source() {
            @Override
            public String name() {
                return "notices";
            }

            @Override
            public Duration interval() {
                return interval;
            }

            @Override
            public List<LiveEvent> read(boolean first) throws IOException {
                List<RegulatorNotices.SourceResult> results = RegulatorNotices.fetch(fetcher);
                if (results.stream().allMatch(r -> r.error().isPresent())) {
                    throw new IOException(
                            "every publisher failed: "
                                    + results.stream()
                                            .map(r -> r.source() + " " + r.error().orElse(""))
                                            .toList());
                }
                LocalDate since = recentSince(clock);
                Instant now = clock.instant();
                List<LiveEvent> out = new ArrayList<>();
                for (RegulatorNotices.SourceResult r : results) {
                    for (RegulatorNotices.Notice n : r.notices()) {
                        if (n.date().isBefore(since)) {
                            continue;
                        }
                        out.add(
                                new LiveEvent(
                                        "notice:" + n.url(),
                                        LiveEvent.Type.NOTICE,
                                        n.source(),
                                        n.title(),
                                        n.url(),
                                        Optional.of(n.date()),
                                        now,
                                        first,
                                        n.programs(),
                                        n.targets()));
                    }
                }
                return out;
            }
        };
    }

    /** DOJ press releases about sanctions breaches: the newest page of the API. */
    static Source doj(EnforcementFeed.Fetcher fetcher, Duration interval, Clock clock) {
        return actions(
                "doj",
                interval,
                clock,
                () ->
                        DojSanctionsParser.parse(
                                new String(
                                        fetcher.get(DojSanctionsParser.page(0)),
                                        StandardCharsets.UTF_8)));
    }

    /** BIS news: enforcement penalties and export and sanctions criminal cases. */
    static Source bis(EnforcementFeed.Fetcher fetcher, Duration interval, Clock clock) {
        return actions(
                "bis",
                interval,
                clock,
                () ->
                        BisEnforcementParser.parse(
                                new String(
                                        fetcher.get(BisEnforcementParser.PAGE),
                                        StandardCharsets.UTF_8)));
    }

    private interface ActionRead {
        List<EnforcementAction> get() throws IOException;
    }

    private static Source actions(String name, Duration interval, Clock clock, ActionRead read) {
        return new Source() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Duration interval() {
                return interval;
            }

            @Override
            public List<LiveEvent> read(boolean first) throws IOException {
                LocalDate since = recentSince(clock);
                Instant now = clock.instant();
                List<LiveEvent> out = new ArrayList<>();
                for (EnforcementAction a : read.get()) {
                    if (a.date().isBefore(since)) {
                        continue;
                    }
                    out.add(
                            new LiveEvent(
                                    "action:" + a.id(),
                                    LiveEvent.Type.ENFORCEMENT,
                                    a.authority(),
                                    a.summary().or(a::party).orElse(a.kind().name()),
                                    a.url(),
                                    Optional.of(a.date()),
                                    now,
                                    first,
                                    a.programs(),
                                    a.targets()));
                }
                return out;
            }
        };
    }

    /**
     * News of suspected breaches in GDELT's 15-minute files. The index file is read on every call
     * and a data file only when a new one is out; the first call reads the last {@code backfill}.
     */
    static Source gdelt(GdeltBreachNews news, Duration interval, Duration backfill) {
        Objects.requireNonNull(news, "news must not be null");
        return new Source() {
            private Instant lastSlot;

            @Override
            public String name() {
                return "news";
            }

            @Override
            public Duration interval() {
                return interval;
            }

            @Override
            public List<LiveEvent> read(boolean first) throws IOException {
                Instant latest =
                        news.latest().orElseThrow(() -> new IOException("GDELT index unreadable"));
                List<SuspectedBreach> found;
                if (lastSlot == null) {
                    found = news.read(backfill);
                } else if (!latest.isAfter(lastSlot)) {
                    return List.of();
                } else {
                    found = new ArrayList<>();
                    Instant from = lastSlot.plus(Duration.ofMinutes(15));
                    if (Duration.between(from, latest).toMinutes() / 15 >= MAX_GDELT_FILES) {
                        from = latest.minus(Duration.ofMinutes(15L * (MAX_GDELT_FILES - 1)));
                    }
                    for (Instant slot = from;
                            !slot.isAfter(latest);
                            slot = slot.plus(Duration.ofMinutes(15))) {
                        try {
                            found.addAll(news.readSlot(slot));
                        } catch (IOException e) {
                            // A file GDELT skipped; the next ones still count
                        }
                    }
                }
                lastSlot = latest;
                return found.stream().map(Sources::news).toList();
            }
        };
    }

    static LiveEvent news(SuspectedBreach b) {
        return new LiveEvent(
                "news:" + b.url(),
                LiveEvent.Type.NEWS,
                b.domain(),
                b.title(),
                b.url(),
                Optional.empty(),
                b.seenAt(),
                false,
                b.programs(),
                b.targets(),
                b.image());
    }

    private static LocalDate recentSince(Clock clock) {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).minusDays(RECENT_DAYS);
    }
}
