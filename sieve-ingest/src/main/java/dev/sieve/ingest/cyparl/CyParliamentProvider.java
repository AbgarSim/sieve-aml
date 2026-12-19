package dev.sieve.ingest.cyparl;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of the House of Representatives of Cyprus from the House's English page of
 * members' biographical notes, as politically exposed persons.
 *
 * <p>Each member card gives the House's member id, the name (family name in capitals first), the
 * party and the electoral district. Dates of birth are only in the free text of each member's own
 * page and are not read. Ids are {@code cy-mp-} plus the member id. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records.
 *
 * @see <a
 *     href="https://www.parliament.cy/en/general-information/composition/members-of-the-house/biographical-notes">House
 *     of Representatives, biographical notes</a>
 */
public final class CyParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.parliament.cy/en/general-information/composition/members-of-the-house/"
                    + "biographical-notes";
    private static final Pattern CARD =
            Pattern.compile(
                    "data-member-id=\"(\\d+)\".*?<h6>([^<]*)</h6>\\s*<p>([^<]*)</p>"
                            + "\\s*<span>([^<]*)</span>",
                    Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");

    /** Creates a provider that reads the House's English biographical notes page. */
    public CyParliamentProvider() {
        super(ListSource.CY_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the biographical notes page
     * @param httpClient the HTTP client to use
     */
    public CyParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CY_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the biographical notes page.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = CARD.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String name = clean(m.group(2));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            StringBuilder role =
                    new StringBuilder("Member of the House of Representatives of Cyprus");
            String district = clean(m.group(4));
            if (!district.isEmpty()) {
                role.append(" for ").append(district);
            }
            String party = clean(m.group(3));
            if (!party.isEmpty()) {
                role.append("; party: ").append(party);
            }
            entities.add(
                    new SanctionedEntity(
                            "cy-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.CY_PARLIAMENT,
                            name(name),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("CY"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CY-PARLIAMENT",
                                            "Member of the House of Representatives of Cyprus",
                                            ListSource.CY_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "House biographical notes page had no members; the page changed",
                    ListSource.CY_PARLIAMENT);
        }
        return entities;
    }

    /** "DEMETRIOU Annita": the leading words in capitals are the family name. */
    private static NameInfo name(String full) {
        String[] words = full.split(" ");
        int split = 0;
        while (split < words.length - 1
                && words[split].equals(words[split].toUpperCase(Locale.ROOT))
                && words[split].chars().anyMatch(Character::isLetter)) {
            split++;
        }
        String family = split == 0 ? null : String.join(" ", List.of(words).subList(0, split));
        String given =
                split == 0 ? null : String.join(" ", List.of(words).subList(split, words.length));
        return new NameInfo(
                full,
                given,
                family,
                null,
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static String clean(String s) {
        StringBuilder out = new StringBuilder();
        Matcher e = ENTITY.matcher(s);
        while (e.find()) {
            int code = Integer.parseInt(e.group(2), e.group(1).isEmpty() ? 10 : 16);
            e.appendReplacement(out, Matcher.quoteReplacement(new String(Character.toChars(code))));
        }
        e.appendTail(out);
        return out.toString()
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
