package dev.sieve.ingest.azmeclis;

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
 * Fetches the deputies of Azerbaijan's parliament, the Milli Məclis, from the parliament's list of
 * deputies, as politically exposed persons.
 *
 * <p>The list ({@code cat-dep.php?cat=51}) is one server-rendered page with a card per deputy: the
 * name as "SURNAME Given Patronymic oğlu|qızı", the electoral district and a photo. The leading
 * upper-case words are the family name, the next word the given name and the rest the patronymic.
 * Gender comes from the patronymic ("oğlu" son, "qızı" daughter, or a Russian "-viç"/"-vna" form)
 * and is left unset when there is none. Ids are {@code az-mp-} plus the deputy's page id. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://meclis.gov.az/cat-dep.php?cat=51&lang=az">Milli Məclis deputies</a>
 */
public final class AzMilliMajlisProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://meclis.gov.az/cat-dep.php?cat=51&lang=az";
    private static final String SITE = "https://meclis.gov.az/";
    private static final Pattern CARD =
            Pattern.compile(
                    "<a href=\"news-dep\\.php\\?id=(\\d+)[^\"]*\">(.*?)</a>", Pattern.DOTALL);
    private static final Pattern NAME =
            Pattern.compile("<div class=\"author-name\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern DISTRICT =
            Pattern.compile("<div class=\"author-profession\">(.*?)</div>", Pattern.DOTALL);
    private static final Pattern PHOTO = Pattern.compile("<img src=\"([^\"]+)\"");

    /** Creates a provider that reads the Milli Məclis list of deputies. */
    public AzMilliMajlisProvider() {
        super(ListSource.AZ_MILLI_MAJLIS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use
     */
    public AzMilliMajlisProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AZ_MILLI_MAJLIS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list page.
     *
     * @param html the page
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(String html) {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String id = card.group(1);
            Matcher n = NAME.matcher(card.group(2));
            if (!n.find()) {
                continue;
            }
            String name = HtmlTables.text(n.group(1));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            Matcher d = DISTRICT.matcher(card.group(2));
            String district = d.find() ? HtmlTables.text(d.group(1)) : "";
            String[] parts = split(name);
            StringBuilder role = new StringBuilder("Deputy of the Milli Məclis (Azerbaijan)");
            if (!district.isEmpty()) {
                role.append("; district: ").append(district);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "az-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.AZ_MILLI_MAJLIS,
                            new NameInfo(
                                    name,
                                    parts[1],
                                    parts[0],
                                    parts[2],
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("AZ"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "AZ-MILLI-MAJLIS",
                                            "Deputy of the Milli Məclis of Azerbaijan",
                                            ListSource.AZ_MILLI_MAJLIS)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Gender gender = gender(parts[2]);
            if (gender != null) {
                entity = entity.withGender(gender);
            }
            Matcher photo = PHOTO.matcher(card.group(2));
            if (photo.find()) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo.group(1),
                                                null,
                                                SITE + "news-dep.php?id=" + id + "&lang=az",
                                                "Milli Məclis",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Milli Məclis list had no deputies; the page changed",
                    ListSource.AZ_MILLI_MAJLIS);
        }
        return entities;
    }

    /**
     * Splits "SURNAME Given Patronymic" into family, given and patronymic.
     *
     * @param name the name as listed
     * @return family name, given name and patronymic; any may be {@code null}
     */
    static String[] split(String name) {
        String[] words = name.split(" ");
        int i = 0;
        StringBuilder family = new StringBuilder();
        while (i < words.length && isUpper(words[i])) {
            family.append(family.isEmpty() ? "" : " ").append(words[i]);
            i++;
        }
        if (family.isEmpty() || i >= words.length) {
            return new String[] {null, null, null};
        }
        String given = words[i];
        String rest = String.join(" ", List.of(words).subList(i + 1, words.length));
        return new String[] {family.toString(), given, rest.isEmpty() ? null : rest};
    }

    private static boolean isUpper(String word) {
        boolean letter = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (Character.isLetter(c)) {
                if (!Character.isUpperCase(c)) {
                    return false;
                }
                letter = true;
            }
        }
        return letter;
    }

    private static Gender gender(String patronymic) {
        if (patronymic == null) {
            return null;
        }
        if (patronymic.endsWith("oğlu") || patronymic.endsWith("viç")) {
            return Gender.MALE;
        }
        if (patronymic.endsWith("qızı") || patronymic.endsWith("vna")) {
            return Gender.FEMALE;
        }
        return null;
    }
}
