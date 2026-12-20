package dev.sieve.ingest.hkpo;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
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
 * Fetches the Principal Officials of the Hong Kong Special Administrative Region from the GovHK
 * directory page, as politically exposed persons.
 *
 * <p>The page groups the officials under headings (secretaries of departments, their deputies,
 * directors of bureaux and others) and gives each one as "Office, Title Name, honours" linking to
 * the official's page. The office becomes the remarks, the courtesy title (Mr, Ms, Mrs, Miss) gives
 * the gender, and the post-nominal honours (GBS, JP, ...) are dropped from the name. Entries the
 * page has commented out are ignored. Ids are {@code hk-po-} plus the slug of the official's page
 * ({@code cs}, {@code fs}, ...), which belongs to the office. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.gov.hk/en/about/govdirectory/po/index.htm">GovHK Principal
 *     Officials</a>
 */
public final class HkPrincipalOfficialsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.gov.hk/en/about/govdirectory/po/index.htm";
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern SECTION =
            Pattern.compile(
                    "<h3 class=\"blockContentTitle\">(.*?)</h3>(.*?)</section>", Pattern.DOTALL);
    private static final Pattern ENTRY =
            Pattern.compile(
                    "<a href=\"/en/about/govdirectory/po/([a-z0-9-]+)\\.htm\">(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern OFFICIAL =
            Pattern.compile("^(.+?), (Mr|Mrs|Ms|Miss|Dr|Professor|Prof) (.+)$");
    private static final Pattern HONOURS = Pattern.compile("(?:,\\s*[A-Z]{2,5})+$");

    /** Creates a provider that reads the GovHK Principal Officials page. */
    public HkPrincipalOfficialsProvider() {
        super(ListSource.HK_PRINCIPAL_OFFICIALS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the Principal Officials page
     * @param httpClient the HTTP client to use
     */
    public HkPrincipalOfficialsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.HK_PRINCIPAL_OFFICIALS,
                uri,
                "text/html",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the Principal Officials page.
     *
     * @param html the page
     * @return one entity per official
     */
    static List<SanctionedEntity> parse(String html) {
        String page = COMMENT.matcher(html).replaceAll("");
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher section = SECTION.matcher(page);
        while (section.find()) {
            String group = text(section.group(1));
            Matcher entry = ENTRY.matcher(section.group(2));
            while (entry.find()) {
                String slug = entry.group(1);
                Matcher official = OFFICIAL.matcher(text(entry.group(2)));
                if (!official.matches() || !seen.add(slug)) {
                    continue;
                }
                String office = official.group(1).strip();
                String title = official.group(2);
                String name = HONOURS.matcher(official.group(3)).replaceAll("").strip();
                if (name.isEmpty()) {
                    continue;
                }
                SanctionedEntity entity =
                        new SanctionedEntity(
                                "hk-po-" + slug,
                                EntityType.INDIVIDUAL,
                                ListSource.HK_PRINCIPAL_OFFICIALS,
                                new NameInfo(
                                        name,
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
                                List.of("HK"),
                                List.of(),
                                List.of(),
                                List.of(),
                                office + " (Hong Kong SAR); " + group,
                                List.of(
                                        new SanctionsProgram(
                                                "HK-PRINCIPAL-OFFICIALS",
                                                "Principal Official of the Hong Kong SAR",
                                                ListSource.HK_PRINCIPAL_OFFICIALS)),
                                null,
                                Instant.now(),
                                Set.of(RiskTopic.PEP),
                                List.of());
                entities.add(
                        switch (title) {
                            case "Mr" -> entity.withGender(Gender.MALE);
                            case "Mrs", "Ms", "Miss" -> entity.withGender(Gender.FEMALE);
                            default -> entity;
                        });
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "GovHK Principal Officials page had no officials; the page changed",
                    ListSource.HK_PRINCIPAL_OFFICIALS);
        }
        return entities;
    }

    private static String text(String html) {
        return html.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
