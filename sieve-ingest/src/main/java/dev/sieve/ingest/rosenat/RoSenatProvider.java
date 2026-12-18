package dev.sieve.ingest.rosenat;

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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Romania's Senate from the Senate's senators page, as politically exposed
 * persons.
 *
 * <p>The page shows each senator twice, once under the parliamentary group and once under the
 * party, with name (family name in capitals first), date of birth and constituency. The provider
 * joins both cards by the senator's id. Ids are {@code ro-sen-} plus the Senate's parliamentarian
 * id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.senat.ro/FisaSenatori.aspx">Senatul României</a>
 */
public final class RoSenatProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.senat.ro/FisaSenatori.aspx";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Pattern CARD =
            Pattern.compile(
                    "href='FisaSenator\\.aspx\\?ParlamentarID=([0-9a-fA-F-]+)'>([^<]+)</a>"
                            + "\\s*<p>Data nasterii:\\s*([0-9.]*)</p>"
                            + "\\s*<p>([^<]*)</p>\\s*<p>([^<]*)</p>");

    /** Creates a provider that reads the Senate's senators page. */
    public RoSenatProvider() {
        super(ListSource.RO_SENAT, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the senators page
     * @param httpClient the HTTP client to use
     */
    public RoSenatProvider(URI uri, HttpClient httpClient) {
        super(ListSource.RO_SENAT, uri, "text/html", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    private record Card(String name, String born, String constituency, List<String> lines) {}

    /**
     * Builds the entities from the senators page.
     *
     * @param html the page
     * @return one entity per senator
     */
    static List<SanctionedEntity> parse(String html) {
        Map<String, Card> cards = new LinkedHashMap<>();
        Matcher m = CARD.matcher(html);
        while (m.find()) {
            String id = m.group(1).toLowerCase(Locale.ROOT);
            Card card =
                    cards.computeIfAbsent(
                            id,
                            k ->
                                    new Card(
                                            clean(m.group(2)),
                                            m.group(3),
                                            clean(m.group(4)),
                                            new ArrayList<>()));
            card.lines().add(clean(m.group(5)));
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, Card> e : cards.entrySet()) {
            Card c = e.getValue();
            if (c.name().isEmpty()) {
                continue;
            }
            String group = null;
            String party = null;
            for (String line : c.lines()) {
                if (line.startsWith("Partid:")) {
                    String p = line.substring("Partid:".length()).strip();
                    if (party == null && !p.isEmpty()) {
                        party = p;
                    }
                } else if (group == null && !line.isEmpty()) {
                    group = line;
                }
            }
            StringBuilder role = new StringBuilder("Senator of Romania");
            String constituency =
                    c.constituency().replaceFirst("^Circumscripţia electorală\\s*", "").strip();
            if (!constituency.isEmpty()) {
                role.append(" for constituency ").append(constituency);
            }
            if (group != null) {
                role.append("; group: ").append(group);
            }
            if (party != null) {
                role.append("; party: ").append(party);
            }
            LocalDate born = date(c.born());
            entities.add(
                    new SanctionedEntity(
                            "ro-sen-" + e.getKey(),
                            EntityType.INDIVIDUAL,
                            ListSource.RO_SENAT,
                            name(c.name()),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("RO"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "RO-SENAT", "Senator of Romania", ListSource.RO_SENAT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate senators page had no senators; the page changed", ListSource.RO_SENAT);
        }
        return entities;
    }

    /** "LAVRIC Sorin": the leading words in capitals are the family name. */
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

    private static LocalDate date(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(s.strip(), DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s.replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
