package dev.sieve.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedsTest {

    static final Instant NOW = Instant.parse("2026-12-11T21:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    static final String RSS =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"><channel><title>Press releases</title>
              <item><title>Russia: Council lists further 12 individuals under restrictive measures</title>
                <link>https://www.consilium.europa.eu/en/press/press-releases/2026/12/11/russia/</link>
                <pubDate>Thu, 11 Dec 2026 14:05:00 GMT</pubDate></item>
              <item><title>Council approves budget for 2027</title>
                <link>https://www.consilium.europa.eu/en/press/press-releases/2026/12/11/budget/</link>
                <pubDate>Thu, 11 Dec 2026 12:00:00 GMT</pubDate></item>
              <item><title>Iran: Council prolongs sanctions</title>
                <link>https://www.consilium.europa.eu/en/press/press-releases/2026/11/02/iran/</link>
                <pubDate>Mon, 2 Nov 2026 10:00:00 GMT</pubDate></item>
            </channel></rss>
            """;

    static final String NEWS_RSS =
            """
            <rss version="2.0"><channel>
              <item><title>Tanker firm charged with evading Iran sanctions - Example Times</title>
                <link>https://news.google.com/rss/articles/abc</link>
                <pubDate>Thu, 11 Dec 2026 20:10:00 GMT</pubDate>
                <source url="https://www.example-times.com">Example Times</source></item>
              <item><title>Markets rally as sanctions talk eases</title>
                <link>https://news.google.com/rss/articles/def</link>
                <pubDate>Thu, 11 Dec 2026 20:00:00 GMT</pubDate></item>
            </channel></rss>
            """;

    static final String ATOM =
            """
            <feed xmlns="http://www.w3.org/2005/Atom"><title>t</title>
              <entry><title>Security Council 1718 Committee Removes One Entry from Its Sanctions List</title>
                <link href="https://press.un.org/en/2026/sc16001.doc.htm"/>
                <updated>2026-12-11T16:30:00Z</updated></entry>
            </feed>
            """;

    static final String GOV_UK =
            """
            {"results": [
              {"title": "UK sanctions relating to Russia: new designations", "link": "/government/news/uk-russia-designations", "public_timestamp": "2026-12-11T10:15:00.000+00:00"},
              {"title": "Minister visits Kenya", "link": "/government/news/kenya", "public_timestamp": "2026-12-11T09:00:00.000+00:00"}
            ]}
            """;

    static Feeds.Spec spec(
            String name, LiveEvent.Type type, java.util.function.Predicate<String> keep) {
        return new Feeds.Spec(
                name,
                "EU Council",
                URI.create("https://example.org/feed"),
                type,
                keep,
                Duration.ofMinutes(2));
    }

    @Test
    void shouldKeepRecentSanctionsAnnouncementsWhenReadingRss() throws IOException {
        List<LiveEvent> events =
                Feeds.events(
                        spec("eu", LiveEvent.Type.NOTICE, Feeds.ABOUT_SANCTIONS),
                        Feeds.parseXml(RSS.getBytes(StandardCharsets.UTF_8)),
                        true,
                        CLOCK);

        assertThat(events).hasSize(1);
        LiveEvent e = events.get(0);
        assertThat(e.id())
                .isEqualTo(
                        "notice:https://www.consilium.europa.eu/en/press/press-releases/2026/12/11/russia/");
        assertThat(e.source()).isEqualTo("EU Council");
        assertThat(e.published())
                .hasValueSatisfying(d -> assertThat(d.toString()).isEqualTo("2026-12-11"));
        assertThat(e.seenAt()).isEqualTo(NOW);
        assertThat(e.seeded()).isTrue();
        assertThat(e.targets()).contains("RU");
    }

    @Test
    void shouldMarkNewsUnverifiedWithItsSiteAndTimeWhenReadingANewsSearch() throws IOException {
        List<LiveEvent> events =
                Feeds.events(
                        spec(
                                "news",
                                LiveEvent.Type.NEWS,
                                dev.sieve.ingest.enforcement.SuspectedBreach::reportsBreach),
                        Feeds.parseXml(NEWS_RSS.getBytes(StandardCharsets.UTF_8)),
                        true,
                        CLOCK);

        assertThat(events).hasSize(1);
        LiveEvent e = events.get(0);
        assertThat(e.verified()).isFalse();
        assertThat(e.seeded()).isFalse();
        assertThat(e.source()).isEqualTo("example-times.com");
        assertThat(e.seenAt()).isEqualTo(Instant.parse("2026-12-11T20:10:00Z"));
        assertThat(e.id()).startsWith("news:");
    }

    @Test
    void shouldReadAtomEntriesWhenTheFeedIsAtom() throws IOException {
        List<Feeds.Entry> entries = Feeds.parseXml(ATOM.getBytes(StandardCharsets.UTF_8));

        assertThat(entries)
                .singleElement()
                .satisfies(
                        en -> {
                            assertThat(en.url())
                                    .isEqualTo("https://press.un.org/en/2026/sc16001.doc.htm");
                            assertThat(en.published())
                                    .hasValue(Instant.parse("2026-12-11T16:30:00Z"));
                        });
    }

    @Test
    void shouldReadGovUkResultsWhenTheSourceIsGovUk() throws IOException {
        List<LiveEvent> events =
                Feeds.events(
                        spec("fcdo", LiveEvent.Type.NOTICE, Feeds.ABOUT_SANCTIONS),
                        Feeds.parseGovUk(GOV_UK.getBytes(StandardCharsets.UTF_8)),
                        false,
                        CLOCK);

        assertThat(events)
                .extracting(LiveEvent::url)
                .containsExactly("https://www.gov.uk/government/news/uk-russia-designations");
    }

    @Test
    void shouldRefuseADoctypeWhenParsing() {
        String evil =
                "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><rss><channel><item><title>&e;</title></item></channel></rss>";

        assertThatThrownBy(() -> Feeds.parseXml(evil.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IOException.class);
    }

    @Test
    void shouldFailWhenThePageIsNotAFeed() {
        assertThatThrownBy(
                        () ->
                                Feeds.parseXml(
                                        "<html><body>hi</body></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IOException.class);
    }
}
