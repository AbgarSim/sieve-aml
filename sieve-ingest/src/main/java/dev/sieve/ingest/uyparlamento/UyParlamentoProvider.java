package dev.sieve.ingest.uyparlamento;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the legislators serving in Uruguay's General Assembly (both the Chamber of Senators and
 * the Chamber of Representatives) from the Parliament's page of legislators of the current
 * legislature, as politically exposed persons.
 *
 * <p>The page lists every legislator in office ("actuante"), titular members and the alternates
 * sitting in their place, each card giving the party, an office (such as the presidency), whether
 * the legislator is titular or an alternate (with the Parliament's note of whom the alternate
 * replaces and for how long), the name, the chamber and, for most, the department. E-mail addresses
 * and photos are not read. The page offers CSV and JSON exports, but these sit behind a browser
 * check, so the HTML page is read. Ids are {@code uy-parl-} plus the slug of the legislator's page.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parlamento.gub.uy/legisladores/ejercicio">Parlamento del Uruguay:
 *     legisladores de la legislatura actual</a>
 */
public final class UyParlamentoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parlamento.gub.uy/legisladores/ejercicio";
    private static final Pattern CARD =
            Pattern.compile("<article class=\"legislator-item\">(.*?)</article>", Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile(
                    "<h3 class=\"legislator-item__name\">\\s*<a href=\"/legisladores/ejercicio/"
                            + "([^\"]+)\"[^>]*>([^<]+)</a>");
    private static final Pattern PARTY =
            Pattern.compile("<div class=\"legislator-item__party\">([^<]*)</div>");
    private static final Pattern DESKTOP_TAGS =
            Pattern.compile("legislator-item__tags--desktop\">(.*?)</h3>", Pattern.DOTALL);
    private static final Pattern OFFICE =
            Pattern.compile("legislator-item__status-cargo\">([^<]*)</div>");
    private static final Pattern ALTERNATE =
            Pattern.compile("text-description=\"([^\"]*)\"[^>]*>\\s*<a [^>]*>\\s*Suplente");
    private static final Pattern DETAIL =
            Pattern.compile("<div class=\"legislator-item__detail\">([^<]*)</div>");

    /** Creates a provider that reads the page of legislators in office. */
    public UyParlamentoProvider() {
        super(ListSource.UY_PARLAMENTO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of legislators
     * @param httpClient the HTTP client to use
     */
    public UyParlamentoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.UY_PARLAMENTO, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the page of legislators.
     *
     * @param html the page
     * @return one entity per legislator in office
     * @throws ListIngestionException if the page lists no legislators
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String c = card.group(1);
            Matcher name = NAME.matcher(c);
            if (!name.find() || !seen.add(name.group(1))) {
                continue;
            }
            String full = clean(name.group(2));
            if (full.isEmpty()) {
                continue;
            }
            Matcher tags = DESKTOP_TAGS.matcher(c);
            String tagHtml = tags.find() ? tags.group(1) : "";
            Matcher alternate = ALTERNATE.matcher(tagHtml);
            String replaces = alternate.find() ? clean(alternate.group(1)) : null;
            List<String> details = new ArrayList<>();
            Matcher detail = DETAIL.matcher(c);
            while (detail.find()) {
                String d = clean(detail.group(1));
                if (!d.isEmpty()) {
                    details.add(d);
                }
            }
            entities.add(
                    entity(
                            name.group(1),
                            full,
                            first(PARTY, c),
                            first(OFFICE, tagHtml),
                            replaces,
                            details));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Uruguay Parliament page had no legislators; the page changed",
                    ListSource.UY_PARLAMENTO);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String slug,
            String full,
            String party,
            String office,
            String replaces,
            List<String> details) {
        StringBuilder role =
                new StringBuilder(
                        replaces == null
                                ? "Member of the General Assembly of Uruguay"
                                : "Alternate serving in the General Assembly of Uruguay");
        if (!details.isEmpty()) {
            role.append("; chamber: ").append(details.get(0));
        }
        if (details.size() > 1) {
            role.append("; department: ")
                    .append(String.join(", ", details.subList(1, details.size())));
        }
        if (!office.isEmpty()) {
            role.append("; office: ").append(office);
        }
        if (!party.isEmpty()) {
            role.append("; party: ").append(party);
        }
        if (replaces != null && !replaces.isEmpty()) {
            role.append("; ").append(replaces);
        }
        return new SanctionedEntity(
                "uy-parl-" + slug,
                EntityType.INDIVIDUAL,
                ListSource.UY_PARLAMENTO,
                new NameInfo(
                        full,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                List.of(),
                List.of(),
                List.of(),
                List.of("UY"),
                List.of(),
                List.of(),
                List.of(),
                role.toString(),
                List.of(
                        new SanctionsProgram(
                                "UY-PARLAMENTO",
                                "Member of the General Assembly of Uruguay",
                                ListSource.UY_PARLAMENTO)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }

    private static String first(Pattern pattern, String html) {
        Matcher m = pattern.matcher(html);
        return m.find() ? clean(m.group(1)) : "";
    }

    private static String clean(String s) {
        return s.replace("&nbsp;", " ")
                .replace("&#039;", "'")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
