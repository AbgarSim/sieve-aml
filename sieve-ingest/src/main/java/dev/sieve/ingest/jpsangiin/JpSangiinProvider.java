package dev.sieve.ingest.jpsangiin;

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
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the members of Japan's House of Councillors from the House's English member list, as
 * politically exposed persons.
 *
 * <p>The list groups members under a heading per parliamentary group; each entry gives title, name
 * (family name in capitals first) and, for members who sit under another name, their legal name.
 * Ids are {@code jp-hc-} plus the member's profile page number. Tagged {@link RiskTopic#PEP}, so
 * the public site does not publish these records.
 *
 * @see <a href="https://www.sangiin.go.jp/eng/index.htm">House of Councillors, Japan</a>
 */
public final class JpSangiinProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.sangiin.go.jp/japanese/joho1/kousei/eng/members/index.htm";
    private static final Pattern HEADING = Pattern.compile("<h3>([^<]*)</h3>");
    private static final Pattern ENTRY =
            Pattern.compile(
                    "<li><a href=\"profile/(\\d+)\\.htm\"[^>]*>\\s*(Mr\\.|Ms\\.)?\\s*([^<(]+?)\\s*"
                            + "(?:\\(Real name:\\s*([^)]+)\\))?\\s*</a></li>");

    /** Creates a provider that reads the House's English member list. */
    public JpSangiinProvider() {
        super(ListSource.JP_SANGIIN, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member list page
     * @param httpClient the HTTP client to use
     */
    public JpSangiinProvider(URI uri, HttpClient httpClient) {
        super(ListSource.JP_SANGIIN, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the member list page.
     *
     * @param html the page
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(String html) {
        List<int[]> headingAt = new ArrayList<>();
        List<String> headings = new ArrayList<>();
        Matcher h = HEADING.matcher(html);
        while (h.find()) {
            headingAt.add(new int[] {h.start()});
            headings.add(clean(h.group(1)));
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = ENTRY.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String name = clean(m.group(3));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            String group = null;
            for (int i = 0; i < headingAt.size() && headingAt.get(i)[0] < m.start(); i++) {
                group = headings.get(i);
            }
            List<NameInfo> aliases = new ArrayList<>();
            if (m.group(4) != null) {
                String legal = clean(m.group(4));
                if (!legal.isEmpty() && !legal.equalsIgnoreCase(name)) {
                    aliases.add(name(legal, NameType.AKA));
                }
            }
            StringBuilder role = new StringBuilder("Member of the House of Councillors of Japan");
            if (group != null && !group.isEmpty() && !group.startsWith("(")) {
                role.append("; group: ").append(group);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "jp-hc-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.JP_SANGIIN,
                            name(name, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("JP"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "JP-SANGIIN",
                                            "Member of the House of Councillors of Japan",
                                            ListSource.JP_SANGIIN)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String title = m.group(2);
            entities.add(
                    "Mr.".equals(title)
                            ? entity.withGender(Gender.MALE)
                            : "Ms.".equals(title) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "House of Councillors member list had no members; the page changed",
                    ListSource.JP_SANGIIN);
        }
        return entities;
    }

    /** "KONISHI Hiroyuki": the leading words in capitals are the family name. */
    private static NameInfo name(String full, NameType type) {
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
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String clean(String s) {
        return s.replace("&amp;", "&").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
    }
}
