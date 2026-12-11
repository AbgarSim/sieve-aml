package dev.sieve.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.ingest.enforcement.EnforcementFeed;
import dev.sieve.ingest.enforcement.SanctionsPrograms;
import dev.sieve.ingest.enforcement.SuspectedBreach;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Sources read from RSS or Atom feeds and from GOV.UK's search API: official announcements that
 * publishers put out during the day, and news searches marked unverified.
 */
final class Feeds {

    /** Titles about sanctions: restrictive measures, designations, asset freezes. */
    static final Predicate<String> ABOUT_SANCTIONS =
            Pattern.compile("(?i)\\b(sanction|restrictive measure|asset freez|embargo|delist)")
                    .asPredicate();

    /** One entry of a feed. */
    record Entry(String title, String url, Optional<Instant> published, Optional<String> site) {}

    /**
     * A feed and what its entries become.
     *
     * @param name the source name in the status list
     * @param publisher who publishes it, shown on each item; for news, the item's own site is shown
     * @param url the feed
     * @param type what its items are
     * @param keep which titles count
     * @param interval time between reads
     */
    record Spec(
            String name,
            String publisher,
            URI url,
            LiveEvent.Type type,
            Predicate<String> keep,
            Duration interval) {}

    private Feeds() {}

    /** The feeds read by default, each with the interval given for its kind. */
    static List<Spec> defaults(Duration official, Duration news) {
        return List.of(
                new Spec(
                        "eu-council",
                        "EU Council",
                        URI.create("https://www.consilium.europa.eu/en/rss/pressreleases.ashx"),
                        LiveEvent.Type.NOTICE,
                        ABOUT_SANCTIONS,
                        official),
                new Spec(
                        "un-press",
                        "UN",
                        URI.create("https://press.un.org/en/rss.xml"),
                        LiveEvent.Type.NOTICE,
                        ABOUT_SANCTIONS,
                        official),
                new Spec(
                        "un-news",
                        "UN News",
                        URI.create("https://news.un.org/feed/subscribe/en/news/all/rss.xml"),
                        LiveEvent.Type.NOTICE,
                        ABOUT_SANCTIONS,
                        official),
                new Spec(
                        "uk-fcdo",
                        "FCDO",
                        govUk("foreign-commonwealth-development-office", "sanctions"),
                        LiveEvent.Type.NOTICE,
                        ABOUT_SANCTIONS,
                        official),
                new Spec(
                        "uk-otsi",
                        "OTSI",
                        govUk("office-of-trade-sanctions-implementation", null),
                        LiveEvent.Type.NOTICE,
                        t -> true,
                        official),
                new Spec(
                        "news-google",
                        "Google News",
                        URI.create(
                                "https://news.google.com/rss/search?q=sanctions+(evasion+OR+violation+OR+breach+OR+smuggling+OR+%22shadow+fleet%22)+when:2d&hl=en-US&gl=US&ceid=US:en"),
                        LiveEvent.Type.NEWS,
                        SuspectedBreach::reportsBreach,
                        news),
                new Spec(
                        "news-bing",
                        "Bing News",
                        URI.create(
                                "https://www.bing.com/news/search?q=sanctions+evasion+OR+sanctions+violation+OR+sanctions+breach&format=rss&qft=sortbydate%3d%221%22"),
                        LiveEvent.Type.NEWS,
                        SuspectedBreach::reportsBreach,
                        news));
    }

    /** GOV.UK's search API for one organisation, newest first. */
    static URI govUk(String organisation, String query) {
        return URI.create(
                "https://www.gov.uk/api/search.json?filter_organisations="
                        + organisation
                        + (query == null ? "" : "&q=" + query)
                        + "&order=-public_timestamp&count=30&fields=title,link,public_timestamp");
    }

    /** A source that reads one feed. */
    static Sources.Source source(Spec spec, EnforcementFeed.Fetcher fetcher, Clock clock) {
        Objects.requireNonNull(spec, "spec must not be null");
        return new Sources.Source() {
            @Override
            public String name() {
                return spec.name();
            }

            @Override
            public Duration interval() {
                return spec.interval();
            }

            @Override
            public List<LiveEvent> read(boolean first) throws IOException {
                byte[] body = fetcher.get(spec.url());
                List<Entry> entries =
                        spec.url().getHost().equals("www.gov.uk")
                                ? parseGovUk(body)
                                : parseXml(body);
                return events(spec, entries, first, clock);
            }
        };
    }

    /** The entries that count, as items; dated ones older than two days are left out. */
    static List<LiveEvent> events(Spec spec, List<Entry> entries, boolean first, Clock clock) {
        Instant now = clock.instant();
        Instant since = now.minus(Duration.ofDays(Sources.RECENT_DAYS));
        List<LiveEvent> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.title().isEmpty()
                    || e.url().isEmpty()
                    || !spec.keep().test(e.title())
                    || e.published().map(p -> p.isBefore(since)).orElse(false)) {
                continue;
            }
            SanctionsPrograms.Found found = SanctionsPrograms.find(e.title());
            boolean news = spec.type() == LiveEvent.Type.NEWS;
            // News carries its own publication time; an announcement is timed when first seen
            Instant seenAt = news ? e.published().filter(p -> !p.isAfter(now)).orElse(now) : now;
            out.add(
                    new LiveEvent(
                            (news ? "news:" : "notice:") + e.url(),
                            spec.type(),
                            news ? e.site().orElse(spec.publisher()) : spec.publisher(),
                            e.title(),
                            e.url(),
                            e.published().map(p -> LocalDate.ofInstant(p, ZoneOffset.UTC)),
                            seenAt,
                            first && !news,
                            found.programs(),
                            found.targets()));
        }
        return out;
    }

    /** RSS 2.0 items or Atom entries. */
    static List<Entry> parseXml(byte[] body) throws IOException {
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            doc = b.parse(new ByteArrayInputStream(body));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Not a feed: " + e.getMessage(), e);
        }
        List<Entry> out = new ArrayList<>();
        NodeList items = doc.getElementsByTagNameNS("*", "item");
        for (int i = 0; i < items.getLength(); i++) {
            Element it = (Element) items.item(i);
            String url = text(it, "link");
            Optional<String> site =
                    child(it, "source")
                            .map(s -> s.getAttribute("url"))
                            .filter(u -> !u.isBlank())
                            .map(Feeds::host);
            out.add(
                    new Entry(
                            clean(text(it, "title")),
                            url.trim(),
                            time(text(it, "pubDate")).or(() -> time(text(it, "date"))),
                            site.or(() -> Optional.ofNullable(host(url)))));
        }
        NodeList entries = doc.getElementsByTagNameNS("*", "entry");
        for (int i = 0; i < entries.getLength(); i++) {
            Element en = (Element) entries.item(i);
            String url = child(en, "link").map(l -> l.getAttribute("href")).orElse("").trim();
            out.add(
                    new Entry(
                            clean(text(en, "title")),
                            url,
                            time(text(en, "published")).or(() -> time(text(en, "updated"))),
                            Optional.ofNullable(host(url))));
        }
        if (items.getLength() == 0 && entries.getLength() == 0) {
            throw new IOException("No items in the feed");
        }
        return out;
    }

    /** GOV.UK search results: title, link and public timestamp. */
    static List<Entry> parseGovUk(byte[] body) throws IOException {
        JsonNode results = new ObjectMapper().readTree(body).path("results");
        if (!results.isArray()) {
            throw new IOException("No results in the GOV.UK response");
        }
        List<Entry> out = new ArrayList<>();
        for (JsonNode r : results) {
            String link = r.path("link").asText("");
            out.add(
                    new Entry(
                            clean(r.path("title").asText("")),
                            link.startsWith("/") ? "https://www.gov.uk" + link : link,
                            time(r.path("public_timestamp").asText("")),
                            Optional.of("gov.uk")));
        }
        return out;
    }

    private static Optional<Element> child(Element parent, String local) {
        NodeList l = parent.getElementsByTagNameNS("*", local);
        return l.getLength() == 0 ? Optional.empty() : Optional.of((Element) l.item(0));
    }

    private static String text(Element parent, String local) {
        return child(parent, local).map(Element::getTextContent).orElse("");
    }

    private static String clean(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    static String host(String url) {
        try {
            String h = URI.create(url.trim()).getHost();
            return h == null ? null : h.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** RFC 822 (RSS) or ISO 8601 (Atom, Dublin Core, GOV.UK) times. */
    static Optional<Instant> time(String s) {
        String v = s.trim();
        if (v.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    ZonedDateTime.parse(
                                    // The weekday adds nothing and some feeds get it wrong
                                    v.replaceFirst("^[A-Za-z]{3},\\s*", ""),
                                    DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant());
        } catch (DateTimeParseException e) {
            // not RFC 822
        }
        try {
            return Optional.of(OffsetDateTime.parse(v).toInstant());
        } catch (DateTimeParseException e) {
            // not ISO with an offset
        }
        try {
            return Optional.of(
                    LocalDate.parse(v.substring(0, Math.min(10, v.length())))
                            .atStartOfDay(ZoneOffset.UTC)
                            .toInstant());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
