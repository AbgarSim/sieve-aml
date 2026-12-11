package dev.sieve.ingest.enforcement;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads what regulators publish for the people who screen: OFAC's recent actions (designations,
 * removals, general licences, advisories), FinCEN's advisories and OFSI's notices on GOV.UK. Each
 * notice is a dated title and a link; the programs and target countries are found in the title.
 */
public final class RegulatorNotices {

    private static final Logger log = LoggerFactory.getLogger(RegulatorNotices.class);

    /**
     * OFAC's recent actions: one entry per day of actions, linked as {@code
     * /recent-actions/YYYYMMDD}.
     */
    public static final URI OFAC = URI.create("https://ofac.treasury.gov/recent-actions");

    /** FinCEN's advisories: a table of title, date and description. */
    public static final URI FINCEN =
            URI.create(
                    "https://www.fincen.gov/resources/advisoriesbulletinsfact-sheets/advisories");

    /** GOV.UK's search API, for OFSI's publications, newest first. */
    public static final URI OFSI =
            URI.create(
                    "https://www.gov.uk/api/search.json?filter_organisations=office-of-financial-sanctions-implementation"
                            + "&order=-public_timestamp&count=40"
                            + "&fields=title,link,public_timestamp,description,content_store_document_type");

    /**
     * One notice.
     *
     * @param source who published it: OFAC, FINCEN or OFSI
     * @param date the publication date
     * @param title the title as published
     * @param url the notice
     * @param kind what the publisher calls it, such as "advisory" or "news_story", may be {@code
     *     null}
     * @param programs the programs the title names
     * @param targets the countries those programs target, as ISO codes
     */
    public record Notice(
            String source,
            LocalDate date,
            String title,
            String url,
            String kind,
            List<String> programs,
            List<String> targets) {

        public Notice {
            Objects.requireNonNull(source, "source must not be null");
            Objects.requireNonNull(date, "date must not be null");
            Objects.requireNonNull(title, "title must not be null");
            Objects.requireNonNull(url, "url must not be null");
            programs = programs == null ? List.of() : List.copyOf(programs);
            targets = targets == null ? List.of() : List.copyOf(targets);
        }

        static Notice of(String source, LocalDate date, String title, String url, String kind) {
            SanctionsPrograms.Found found = SanctionsPrograms.find(title);
            return new Notice(source, date, title, url, kind, found.programs(), found.targets());
        }
    }

    /**
     * One publisher's outcome.
     *
     * @param source the publisher
     * @param notices what was read, empty when the fetch failed
     * @param error why the fetch failed, if it did
     */
    public record SourceResult(String source, List<Notice> notices, Optional<String> error) {}

    private static final Pattern OFAC_LINK =
            Pattern.compile(
                    "(?s)<a[^>]+href=\"((?:https://ofac\\.treasury\\.gov)?/recent-actions/(\\d{8})[^\"]*)\"[^>]*>(.*?)</a>");
    private static final Pattern ROW = Pattern.compile("(?s)<tr[^>]*>(.*?)</tr>");
    private static final Pattern CELL = Pattern.compile("(?s)<td[^>]*>(.*?)</td>");
    private static final Pattern HREF = Pattern.compile("href=(?:\"([^\"]+)\"|([^\\s>\"]+))");
    private static final Pattern MDY = Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})");
    private static final DateTimeFormatter COMPACT = DateTimeFormatter.BASIC_ISO_DATE;

    private RegulatorNotices() {}

    /**
     * Fetches every publisher; one that fails is reported and the others still count.
     *
     * @param fetcher fetches a URL's body
     * @return one result per publisher
     */
    public static List<SourceResult> fetch(EnforcementFeed.Fetcher fetcher) {
        Objects.requireNonNull(fetcher, "fetcher must not be null");
        List<SourceResult> out = new ArrayList<>();
        out.add(read("OFAC", () -> parseOfac(text(fetcher, OFAC))));
        out.add(read("FINCEN", () -> parseFincen(text(fetcher, FINCEN))));
        out.add(read("OFSI", () -> parseOfsi(text(fetcher, OFSI))));
        return out;
    }

    private interface Read {
        List<Notice> get() throws IOException;
    }

    private static SourceResult read(String source, Read read) {
        try {
            List<Notice> notices = read.get();
            if (notices.isEmpty()) {
                return new SourceResult(source, List.of(), Optional.of("no notices found"));
            }
            log.info("Regulator notices read [source={}, notices={}]", source, notices.size());
            return new SourceResult(source, notices, Optional.empty());
        } catch (IOException | RuntimeException e) {
            log.warn("Regulator notices failed [source={}]", source, e);
            return new SourceResult(source, List.of(), Optional.of(String.valueOf(e.getMessage())));
        }
    }

    private static String text(EnforcementFeed.Fetcher fetcher, URI uri) throws IOException {
        return new String(fetcher.get(uri), StandardCharsets.UTF_8);
    }

    /**
     * Parses OFAC's recent actions page: each link to {@code /recent-actions/YYYYMMDD} is one day's
     * actions, its text the summary.
     *
     * @param html the page
     * @return the notices, newest first as the page lists them
     */
    public static List<Notice> parseOfac(String html) {
        Map<String, Notice> byUrl = new LinkedHashMap<>();
        Matcher m = OFAC_LINK.matcher(html);
        while (m.find()) {
            String title = Html.text(m.group(3)).trim();
            if (title.isEmpty()) {
                continue;
            }
            LocalDate date;
            try {
                date = LocalDate.parse(m.group(2), COMPACT);
            } catch (DateTimeParseException e) {
                continue;
            }
            String href = m.group(1);
            String url = href.startsWith("http") ? href : "https://ofac.treasury.gov" + href;
            byUrl.putIfAbsent(url, Notice.of("OFAC", date, title, url, "recent_action"));
        }
        return new ArrayList<>(byUrl.values());
    }

    /**
     * Parses FinCEN's advisories table: title (linked), date (M/D/YYYY), description.
     *
     * @param html the page
     * @return the notices
     */
    public static List<Notice> parseFincen(String html) {
        List<Notice> out = new ArrayList<>();
        Matcher rows = ROW.matcher(html);
        while (rows.find()) {
            List<String> cells = new ArrayList<>();
            Matcher c = CELL.matcher(rows.group(1));
            while (c.find()) {
                cells.add(c.group(1));
            }
            if (cells.size() < 2) {
                continue;
            }
            Matcher d = MDY.matcher(Html.text(cells.get(1)));
            Matcher h = HREF.matcher(cells.get(0));
            if (!d.find() || !h.find()) {
                continue;
            }
            LocalDate date;
            try {
                date =
                        LocalDate.of(
                                Integer.parseInt(d.group(3)),
                                Integer.parseInt(d.group(1)),
                                Integer.parseInt(d.group(2)));
            } catch (RuntimeException e) {
                continue;
            }
            String href = h.group(1) != null ? h.group(1) : h.group(2);
            String url = href.startsWith("http") ? href : "https://www.fincen.gov" + href;
            String title = Html.text(cells.get(0)).trim();
            String description = cells.size() > 2 ? Html.text(cells.get(2)).trim() : "";
            String full = description.isEmpty() ? title : title + ": " + description;
            out.add(Notice.of("FINCEN", date, full, url, "advisory"));
        }
        return out;
    }

    /**
     * Parses GOV.UK search results for OFSI's publications.
     *
     * @param json the search API's answer
     * @return the notices
     * @throws IOException if the answer is not JSON
     */
    public static List<Notice> parseOfsi(String json) throws IOException {
        List<Notice> out = new ArrayList<>();
        for (JsonNode r : new ObjectMapper().readTree(json).path("results")) {
            String title = r.path("title").asText("").trim();
            String link = r.path("link").asText("");
            String stamp = r.path("public_timestamp").asText("");
            if (title.isEmpty() || link.isEmpty() || stamp.length() < 10) {
                continue;
            }
            LocalDate date;
            try {
                date = OffsetDateTime.parse(stamp).toLocalDate();
            } catch (DateTimeParseException e) {
                try {
                    date = LocalDate.parse(stamp.substring(0, 10));
                } catch (DateTimeParseException e2) {
                    continue;
                }
            }
            String url = link.startsWith("http") ? link : "https://www.gov.uk" + link;
            String kind = r.path("content_store_document_type").asText(null);
            out.add(Notice.of("OFSI", date, title, url, kind));
        }
        return out;
    }
}
