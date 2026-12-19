package dev.sieve.ingest.kyparl;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
import dev.sieve.ingest.HtmlTables;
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
 * Fetches the members of the Parliament of the Cayman Islands from the Parliament's page of current
 * members, as politically exposed persons.
 *
 * <p>The page lists the members of the 2025-2029 term: the Speaker, the Premier and Cabinet
 * ministers, the two ex-officio members (Deputy Governor and Attorney General), government and
 * opposition members. Each member block ({@code member-select-main}) gives a photo, the styled name
 * ("Hon.", "Mr.", post-nominals such as "JP, MP"), the office, the constituency and a link to the
 * member's biography. Styles, post-nominals and a nickname in brackets are removed from the name;
 * "Mr.", "Mrs." and "Ms." give the gender. Other cards on the page (an older carousel of ministers)
 * are not read. Ids are {@code ky-mp-} plus the number of the member's block. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://parliament.ky/members/">Parliament of the Cayman Islands, current
 *     members</a>
 */
public final class KyParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://parliament.ky/members/";
    private static final Pattern BLOCK =
            Pattern.compile(
                    "<div class=\"member-select-main\" id=\"the_pop_id(\\d+)\">(.*?)"
                            + "<div class=\"member-select-links\">(.*?)</div>",
                    Pattern.DOTALL);
    private static final Pattern IMAGE =
            Pattern.compile("<img\\b[^>]*?\\bsrc=\"(https://[^\"]+)\"");
    private static final Pattern HEAD =
            Pattern.compile("<h1>(.*?)</h1>\\s*(?:<p>(.*?)</p>)?", Pattern.DOTALL);
    private static final Pattern LINK = Pattern.compile("href=\"(https://[^\"]+)\"");
    private static final Pattern STYLE =
            Pattern.compile("^(?:(?:Hon\\.?|Honourable|Mr\\.?|Mrs\\.?|Ms\\.?|Dr\\.?)\\s+)+");
    private static final Pattern NICKNAME = Pattern.compile("\\s*\\([^)]*\\)");
    private static final Pattern HONOURS =
            Pattern.compile("(?:\\s+(?:CCI|OCI|JP|MP|KC|QC|MBE|OBE|CBE|Cert\\.?|Hon\\.?))+$");

    /** Creates a provider that reads the Parliament's page of current members. */
    public KyParliamentProvider() {
        super(ListSource.KY_PARLIAMENT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of current members
     * @param httpClient the HTTP client to use
     */
    public KyParliamentProvider(URI uri, HttpClient httpClient) {
        super(ListSource.KY_PARLIAMENT, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the member blocks of the page.
     *
     * @param html the page
     * @return one entity per member, each once
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher block = BLOCK.matcher(html);
        while (block.find()) {
            Matcher head = HEAD.matcher(block.group(2));
            if (!head.find() || !seen.add(block.group(1))) {
                continue;
            }
            String styled = HtmlTables.text(head.group(1));
            String name = name(styled);
            if (name.isEmpty()) {
                continue;
            }
            String office = head.group(2) == null ? "" : HtmlTables.text(head.group(2));
            String constituency = HtmlTables.text(block.group(3));
            StringBuilder role = new StringBuilder("Parliament of the Cayman Islands");
            if (!office.isEmpty()) {
                role.append(": ").append(office);
            }
            if (!constituency.isEmpty()) {
                role.append("; constituency: ").append(constituency);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "ky-mp-" + block.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.KY_PARLIAMENT,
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
                            List.of("KY"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "KY-PARLIAMENT",
                                            "Member of the Parliament of the Cayman Islands",
                                            ListSource.KY_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            if (styled.startsWith("Mr.") || styled.startsWith("Mr ")) {
                entity = entity.withGender(Gender.MALE);
            } else if (styled.startsWith("Mrs") || styled.startsWith("Ms")) {
                entity = entity.withGender(Gender.FEMALE);
            }
            Matcher img = IMAGE.matcher(block.group(2));
            if (img.find()) {
                Matcher link = LINK.matcher(block.group(3));
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                img.group(1),
                                                null,
                                                link.find() ? link.group(1) : DEFAULT_URL,
                                                "Parliament of the Cayman Islands",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Cayman Islands Parliament page listed no members; the page changed",
                    ListSource.KY_PARLIAMENT);
        }
        return entities;
    }

    /**
     * Removes styles, post-nominals and a bracketed nickname from a listed name.
     *
     * @param styled the name as on the page, such as "Mr. Dwayne S. Seymour CCI, JP, MP"
     * @return the name alone
     */
    static String name(String styled) {
        String s = styled.split(",", 2)[0];
        s = STYLE.matcher(s.strip()).replaceAll("");
        s = NICKNAME.matcher(s).replaceAll("");
        return HONOURS.matcher(s.strip()).replaceAll("").replaceAll("\\s+", " ").strip();
    }
}
