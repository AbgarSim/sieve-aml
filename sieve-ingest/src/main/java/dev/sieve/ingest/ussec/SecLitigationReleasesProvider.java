package dev.sieve.ingest.ussec;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.StableIds;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the parties named in the SEC's litigation releases: the defendants of civil actions the
 * Securities and Exchange Commission has brought in federal court, from 1995 on.
 *
 * <p>The litigation-releases page lists one hundred releases a page ({@code ?page=1} and on, the
 * last page linked from the pager), each with its date, the respondents' caption linked to the
 * release and the release number. The first page is read for the number of pages and the rest are
 * read while the request is built. Each caption is split into its parties ({@link CaseParties});
 * parts labelled "Relief Defendants" (people holding funds who are not charged) are left out, as
 * are a scheme name before a colon ("CryptoFX: ...") and bare surnames ("Adondakis, et al."). A
 * party named in several releases is one record, with every release in the remarks and a link to
 * each. Ids are {@code us-sec-lr-} plus a hash of the name. Records are tagged {@link
 * RiskTopic#REGULATORY}.
 *
 * @see <a href="https://www.sec.gov/enforcement-litigation/litigation-releases">SEC: Litigation
 *     Releases</a>
 */
public final class SecLitigationReleasesProvider extends AbstractListProvider {

    /** The first page of the SEC's litigation releases. */
    public static final String DEFAULT_URL =
            "https://www.sec.gov/enforcement-litigation/litigation-releases";

    private static final String SITE = "https://www.sec.gov";
    private static final int MAX_PAGES = 400;
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "SEC-LITIGATION",
                    "SEC civil action (litigation release)",
                    ListSource.US_SEC_LITIGATION);
    private static final Pattern ROW =
            Pattern.compile("<tr class=\"pr-list-page-row\">(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile("<time datetime=\"(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern CAPTION =
            Pattern.compile(
                    "release-view__respondents'>\\s*<a href='([^']+)'>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern NUMBER =
            Pattern.compile(
                    "Release No\\.</span>\\s*<span class=\"view-table_subfield_value\">([^<]*)<");
    private static final Pattern LAST_PAGE = Pattern.compile("href=\"\\?page=(\\d+)\"");
    private static final Pattern RELIEF = Pattern.compile("(?i),?\\s*relief defendants?\\s*$");
    private static final Pattern ROLE =
            Pattern.compile("(?i),?\\s*(?:defendants?|respondents?)\\s*$");
    private static final Pattern LABEL = Pattern.compile("^[^:;,]{1,40}:\\s+");

    private volatile List<byte[]> laterPages = List.of();

    /** Creates a provider that reads the SEC's litigation releases. */
    public SecLitigationReleasesProvider() {
        super(ListSource.US_SEC_LITIGATION, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the first page of the releases
     * @param httpClient the HTTP client to use
     */
    public SecLitigationReleasesProvider(URI uri, HttpClient httpClient) {
        super(ListSource.US_SEC_LITIGATION, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        int last = lastPage(new String(get(client, sourceUri()), StandardCharsets.UTF_8));
        List<byte[]> pages = new ArrayList<>();
        for (int page = 1; page <= Math.min(last, MAX_PAGES); page++) {
            pages.add(get(client, URI.create(sourceUri() + "?page=" + page)));
        }
        laterPages = pages;
        return builder.setHeader("User-Agent", SecPauseProvider.USER_AGENT).GET().build();
    }

    private static byte[] get(HttpClient client, URI uri) throws IOException, InterruptedException {
        HttpResponse<byte[]> response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(60))
                                .header("Accept", "text/html")
                                .header("User-Agent", SecPauseProvider.USER_AGENT)
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(
                    "SEC litigation releases page failed [status="
                            + response.statusCode()
                            + ", uri="
                            + uri
                            + "]");
        }
        return response.body();
    }

    /** The highest page number the pager links ({@code ?page=120}), or 0 when there is none. */
    static int lastPage(String html) {
        int last = 0;
        Matcher m = LAST_PAGE.matcher(html);
        while (m.find()) {
            last = Math.max(last, Integer.parseInt(m.group(1)));
        }
        return last;
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        List<byte[]> pages = new ArrayList<>();
        pages.add(body);
        pages.addAll(laterPages);
        Map<String, Party> parties = new LinkedHashMap<>();
        int releases = 0;
        for (byte[] page : pages) {
            for (Release r : releases(new String(page, StandardCharsets.UTF_8))) {
                releases++;
                for (CaseParties p : CaseParties.split(caption(r.caption()))) {
                    String name = p.name().strip();
                    if (name.isEmpty()
                            || (!name.contains(" ") && !CaseParties.looksLikeOrganisation(name))) {
                        continue;
                    }
                    Party party =
                            parties.computeIfAbsent(
                                    name.toLowerCase(Locale.ROOT), k -> new Party(name));
                    party.aliases.addAll(p.aliases());
                    party.releases.add(r);
                }
            }
        }
        if (parties.isEmpty()) {
            throw new ListIngestionException(
                    "The SEC litigation releases page lists no releases; the page changed",
                    ListSource.US_SEC_LITIGATION);
        }
        StableIds ids = new StableIds("us-sec-lr-");
        Instant now = Instant.now();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Party p : parties.values()) {
            entities.add(p.toEntity(ids.next(p.name), now));
        }
        log.info(
                "Parsed SEC litigation releases [pages={}, releases={}, parties={}]",
                pages.size(),
                releases,
                entities.size());
        return entities;
    }

    /**
     * Returns a caption with the relief defendants, role labels and a leading scheme name left out.
     *
     * @param caption the caption as listed
     * @return the caption naming the defendants only
     */
    static String caption(String caption) {
        StringJoiner kept = new StringJoiner("; ");
        for (String chunk : caption.split(";")) {
            String c = chunk.strip();
            if (c.isEmpty() || RELIEF.matcher(c).find()) {
                continue;
            }
            c = ROLE.matcher(c).replaceFirst("");
            kept.add(c);
        }
        return LABEL.matcher(kept.toString()).replaceFirst("");
    }

    /**
     * Reads the releases listed on one page.
     *
     * @param html the page
     * @return the releases in page order
     */
    static List<Release> releases(String html) {
        List<Release> out = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            String r = row.group(1);
            Matcher caption = CAPTION.matcher(r);
            if (!caption.find()) {
                continue;
            }
            Matcher date = DATE.matcher(r);
            Matcher number = NUMBER.matcher(r);
            String href = caption.group(1).replace("&amp;", "&");
            out.add(
                    new Release(
                            HtmlTables.text(caption.group(2)),
                            href.startsWith("/") ? SITE + href : href,
                            number.find() ? number.group(1).strip() : null,
                            date.find() ? LocalDate.parse(date.group(1)) : null));
        }
        return out;
    }

    /**
     * One litigation release.
     *
     * @param caption the respondents as listed
     * @param url the release page
     * @param number the release number, such as "LR-26726"
     * @param date the release date
     */
    record Release(String caption, String url, String number, LocalDate date) {}

    /** One party while the releases are read. */
    private static final class Party {
        private final String name;
        private final Set<String> aliases = new LinkedHashSet<>();
        private final Set<Release> releases = new LinkedHashSet<>();

        Party(String name) {
            this.name = name;
        }

        SanctionedEntity toEntity(String id, Instant now) {
            List<NameInfo> akas = new ArrayList<>();
            for (String alias : aliases) {
                if (!alias.equals(name)) {
                    akas.add(new NameInfo(alias, null, null, null, null, NameType.AKA, null, null));
                }
            }
            List<String> remarks = new ArrayList<>();
            List<EntityLink> links = new ArrayList<>();
            LocalDate first = null;
            for (Release r : releases) {
                remarks.add(
                        "SEC litigation release "
                                + (r.number() == null ? "" : r.number() + " ")
                                + (r.date() == null ? "" : "(" + r.date() + ") ")
                                + "naming: "
                                + r.caption());
                links.add(
                        new EntityLink(
                                r.url(),
                                r.number() == null ? r.caption() : r.number(),
                                LinkKind.SOURCE_PAGE,
                                r.date()));
                if (r.date() != null && (first == null || r.date().isBefore(first))) {
                    first = r.date();
                }
            }
            return new SanctionedEntity(
                            id,
                            CaseParties.looksLikeOrganisation(name)
                                    ? EntityType.ORGANIZATION
                                    : EntityType.INDIVIDUAL,
                            ListSource.US_SEC_LITIGATION,
                            new NameInfo(
                                    name,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    null),
                            akas,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            String.join("\n", remarks),
                            List.of(PROGRAM),
                            first == null ? null : first.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            now,
                            Set.of(RiskTopic.REGULATORY),
                            List.of())
                    .withLinks(links);
        }
    }
}
