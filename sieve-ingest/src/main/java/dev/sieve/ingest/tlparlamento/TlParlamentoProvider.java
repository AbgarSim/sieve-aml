package dev.sieve.ingest.tlparlamento;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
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
 * Fetches the members of Timor-Leste's National Parliament from the Parliament's page of
 * parliamentary groups (bancadas), as politically exposed persons.
 *
 * <p>Without a query the page shows the current legislature (VI Legislatura, 2023–2028). Each party
 * has a panel headed "PARTY - Deputados" listing its members with a photo and a link to the
 * member's page ({@code /deputados/<number>}). A nickname the page gives in quotes is kept as a
 * weak alias. Ids are {@code tl-mp-} plus the member's page number. Tagged {@link RiskTopic#PEP},
 * so the public site does not publish these records.
 *
 * @see <a href="https://www.parlamento.tl/bancadas">Parlamento Nacional, bancadas parlamentares</a>
 */
public final class TlParlamentoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.parlamento.tl/bancadas";
    private static final Pattern PARTY =
            Pattern.compile("<h3\\b[^>]*>\\s*([^<]+?)\\s+-\\s+Deputados\\s*</h3>");
    private static final Pattern MEMBER =
            Pattern.compile(
                    "(?:<img\\s+src=\"(https://[^\"]+)\"[^>]*>\\s*)?"
                            + "<a\\s+href=\"https?://www\\.parlamento\\.tl/deputados/(\\d+)\"[^>]*>"
                            + "(.*?)</a>",
                    Pattern.DOTALL);
    private static final Pattern NICKNAME = Pattern.compile("\\s*[\"“]([^\"”]+)[\"”]\\s*");

    /** Creates a provider that reads the Parliament's page of parliamentary groups. */
    public TlParlamentoProvider() {
        super(ListSource.TL_PARLAMENTO_NACIONAL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of parliamentary groups
     * @param httpClient the HTTP client to use
     */
    public TlParlamentoProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.TL_PARLAMENTO_NACIONAL,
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
     * Builds the entities from the party panels of the page.
     *
     * @param html the page
     * @return one entity per member, each once
     * @throws ListIngestionException if the page lists no members
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        List<int[]> bounds = new ArrayList<>();
        List<String> parties = new ArrayList<>();
        Matcher p = PARTY.matcher(html);
        while (p.find()) {
            bounds.add(new int[] {p.end(), html.length()});
            parties.add(HtmlTables.text(p.group(1)));
            if (bounds.size() > 1) {
                bounds.get(bounds.size() - 2)[1] = p.start();
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (int i = 0; i < bounds.size(); i++) {
            Matcher m = MEMBER.matcher(html).region(bounds.get(i)[0], bounds.get(i)[1]);
            while (m.find()) {
                String listed = HtmlTables.text(m.group(3));
                if (listed.isEmpty() || !seen.add(m.group(2))) {
                    continue;
                }
                entities.add(entity(m.group(2), listed, parties.get(i), m.group(1)));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Timor-Leste Parliament page listed no members; the page changed",
                    ListSource.TL_PARLAMENTO_NACIONAL);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String number, String listed, String party, String image) {
        Matcher nick = NICKNAME.matcher(listed);
        List<NameInfo> aliases = new ArrayList<>();
        String name = listed;
        if (nick.find()) {
            String nickname = nick.group(1).strip();
            name = nick.replaceAll(" ").strip();
            aliases.add(
                    new NameInfo(
                            nickname,
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.WEAK,
                            ScriptType.LATIN));
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "tl-mp-" + number,
                        EntityType.INDIVIDUAL,
                        ListSource.TL_PARLAMENTO_NACIONAL,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("TL"),
                        List.of(),
                        List.of(),
                        List.of(),
                        "Member of the National Parliament of Timor-Leste; party: " + party,
                        List.of(
                                new SanctionsProgram(
                                        "TL-PARLAMENTO-NACIONAL",
                                        "Member of the National Parliament of Timor-Leste",
                                        ListSource.TL_PARLAMENTO_NACIONAL)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (image == null) {
            return entity;
        }
        return entity.withImages(
                List.of(
                        new EntityImage(
                                image,
                                null,
                                "https://www.parlamento.tl/deputados/" + number,
                                "Parlamento Nacional de Timor-Leste",
                                null)));
    }
}
