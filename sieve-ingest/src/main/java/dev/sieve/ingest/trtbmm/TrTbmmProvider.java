package dev.sieve.ingest.trtbmm;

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
import dev.sieve.ingest.DebarmentNames;
import dev.sieve.ingest.HtmlTables;
import dev.sieve.ingest.HttpClientFactory;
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
 * Fetches the members of the Grand National Assembly of Türkiye (Türkiye Büyük Millet Meclisi,
 * TBMM) from the Assembly's list of all deputies, as politically exposed persons.
 *
 * <p>The list ({@code /milletvekili/AllList}) groups the deputies of the current term by electoral
 * district (province), each with a link to the deputy's page and the party, or {@code BAĞIMSIZ} for
 * an independent. Names are written with the surname in capitals, which splits them into given name
 * and surname. Ids are {@code tr-mp-} plus the Assembly's deputy id. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records.
 *
 * <p>The site refuses GitHub's cloud runners, so this list is fetched by the Blocked sources
 * workflow on the project's own runner.
 *
 * @see <a href="https://www.tbmm.gov.tr/milletvekili/AllList">TBMM: Milletvekilleri</a>
 */
public final class TrTbmmProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.tbmm.gov.tr/milletvekili/AllList";
    private static final String SITE = "https://www.tbmm.gov.tr";
    private static final Locale TURKISH = Locale.forLanguageTag("tr");

    private static final Pattern DISTRICT = Pattern.compile("aria-current=\"true\">([^<]+)</li>");
    private static final Pattern MEMBER =
            Pattern.compile(
                    "<a href=\"(/milletvekili/milletvekilidetay\\?[^\"]*?Id=([0-9A-Fa-f-]+))\""
                            + "[^>]*>([^<]+)</a>\\s*</div>\\s*<div class=\"col-md-4[^\"]*\">"
                            + "([^<]*)</div>");
    private static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "TR-TBMM",
                    "Member of the Grand National Assembly of Türkiye",
                    ListSource.TR_TBMM);

    /** Creates a provider that reads the Assembly's list of deputies. */
    public TrTbmmProvider() {
        this(URI.create(DEFAULT_URL), null);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use, or {@code null} for the default
     */
    public TrTbmmProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.TR_TBMM,
                uri,
                "text/html",
                httpClient == null
                        ? HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30))
                        : httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        String html = new String(body, StandardCharsets.UTF_8);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (String block : html.split("<ul class=\"list-group tbmm-list-ul\"")) {
            Matcher district = DISTRICT.matcher(block);
            String place = district.find() ? HtmlTables.text(district.group(1)) : null;
            Matcher m = MEMBER.matcher(block);
            while (m.find()) {
                String id = m.group(2).toLowerCase(Locale.ROOT);
                String name = HtmlTables.text(m.group(3));
                if (name.isEmpty() || !seen.add(id)) {
                    continue;
                }
                String party = HtmlTables.text(m.group(4));
                entities.add(
                        entity(
                                id,
                                name,
                                party.isEmpty() ? null : party,
                                place,
                                SITE + m.group(1).replace("&amp;", "&")));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "TBMM list has no deputies; the page changed", ListSource.TR_TBMM);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id, String name, String party, String district, String page) {
        String[] split = split(name);
        StringBuilder role = new StringBuilder("Member of the Grand National Assembly (Türkiye)");
        if (party != null) {
            role.append("; party: ").append(party);
            if (party.toUpperCase(TURKISH).equals("BAĞIMSIZ")) {
                role.append(" (independent)");
            }
        }
        if (district != null) {
            role.append("; electoral district: ").append(district);
        }
        return new SanctionedEntity(
                        "tr-mp-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.TR_TBMM,
                        new NameInfo(
                                name,
                                split[0],
                                split[1],
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(name)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("TR"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(PROGRAM),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of())
                .withLinks(List.of(new EntityLink(page, name, LinkKind.SOURCE_PAGE, null)));
    }

    /**
     * Splits a name written with the surname in capitals ({@code Ayşe Sibel ERSOY}) into given name
     * and surname.
     *
     * @param name the name as listed
     * @return the given name and the surname, either {@code null} when the name has no such split
     */
    static String[] split(String name) {
        String[] words = name.split(" ");
        int first = words.length;
        while (first > 0 && isCapitals(words[first - 1])) {
            first--;
        }
        if (first == 0 || first == words.length) {
            return new String[] {null, null};
        }
        return new String[] {
            String.join(" ", List.of(words).subList(0, first)),
            String.join(" ", List.of(words).subList(first, words.length))
        };
    }

    private static boolean isCapitals(String word) {
        return word.chars().anyMatch(Character::isLetter) && word.equals(word.toUpperCase(TURKISH));
    }
}
