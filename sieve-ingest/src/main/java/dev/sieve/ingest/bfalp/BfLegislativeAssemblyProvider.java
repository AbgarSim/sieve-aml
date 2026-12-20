package dev.sieve.ingest.bfalp;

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
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the deputies of Burkina Faso's Legislative Assembly of the People (Assemblée législative
 * du peuple) from the Assembly's list of deputies, as politically exposed persons.
 *
 * <p>The page {@code depute/depute} shows the President of the Assembly on top, then one card per
 * deputy with a photo and the name as published (family name in capitals; a married woman's two
 * family names joined by a slash, such as {@code BAKYONO/BAYALA Estelle}). The page gives no party,
 * constituency or date of birth. When the name holds a slash, each family name is also kept as an
 * alias. Ids are {@code bf-alp-} plus a hash of the name, as the page gives no id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.assembleenationale.bf/depute/depute">Assemblée législative du peuple du
 *     Burkina Faso, list of deputies</a>
 */
public final class BfLegislativeAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.assembleenationale.bf/depute/depute";
    private static final String SITE = "https://www.assembleenationale.bf";
    private static final String ROLE =
            "Member of the Legislative Assembly of the People of Burkina Faso";
    private static final Pattern PRESIDENT =
            Pattern.compile(
                    "<div><strong>(.*?)</strong></div>\\s*<span class=\"text-md\">(.*?)</span>",
                    Pattern.DOTALL);
    private static final Pattern CARD =
            Pattern.compile(
                    "<img\\b[^>]*?\\bsrc=\"\\s*([^\"]*?)\\s*\"[^>]*>\\s*"
                            + "<div class=\"w-full text-center\">\\s*<strong>(.*?)</strong>",
                    Pattern.DOTALL);
    private static final Pattern SLASHED = Pattern.compile("^(\\S+)/(\\S+)\\s+(.+)$");

    /** Creates a provider that reads the Assembly's list of deputies. */
    public BfLegislativeAssemblyProvider() {
        super(ListSource.BF_LEGISLATIVE_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies
     * @param httpClient the HTTP client to use
     */
    public BfLegislativeAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BF_LEGISLATIVE_ASSEMBLY,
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
     * Builds the entities from the list of deputies.
     *
     * @param html the page
     * @return one entity per deputy, each once
     * @throws ListIngestionException if the page lists no deputies
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        String presidentName = null;
        String presidentOffice = null;
        Matcher president = PRESIDENT.matcher(html);
        if (president.find()) {
            presidentName = HtmlTables.text(president.group(1));
            presidentOffice = HtmlTables.text(president.group(2));
        }
        StableIds ids = new StableIds("bf-alp-");
        Set<String> seen = new HashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher card = CARD.matcher(html);
        while (card.find()) {
            String name = HtmlTables.text(card.group(2));
            String office =
                    name.equalsIgnoreCase(presidentName == null ? "" : presidentName)
                            ? presidentOffice
                            : null;
            String photo = card.group(1);
            add(
                    entities,
                    seen,
                    ids,
                    name,
                    office,
                    photo.startsWith("/") && !photo.contains(" ") ? SITE + photo : null);
        }
        if (presidentName != null) {
            add(entities, seen, ids, presidentName, presidentOffice, null);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Burkina Faso Assembly page listed no deputies; the page changed",
                    ListSource.BF_LEGISLATIVE_ASSEMBLY);
        }
        return entities;
    }

    private static void add(
            List<SanctionedEntity> entities,
            Set<String> seen,
            StableIds ids,
            String name,
            String office,
            String photo) {
        if (name.isEmpty() || !seen.add(name.toLowerCase(Locale.ROOT))) {
            return;
        }
        List<NameInfo> aliases = new ArrayList<>();
        Matcher slashed = SLASHED.matcher(name);
        if (slashed.matches()) {
            aliases.add(alias(slashed.group(1) + " " + slashed.group(3)));
            aliases.add(alias(slashed.group(2) + " " + slashed.group(3)));
        }
        String remarks = office == null || office.isEmpty() ? ROLE : ROLE + "; " + office;
        SanctionedEntity entity =
                new SanctionedEntity(
                        ids.next(name),
                        EntityType.INDIVIDUAL,
                        ListSource.BF_LEGISLATIVE_ASSEMBLY,
                        new NameInfo(
                                name,
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.copyOf(aliases),
                        List.of(),
                        List.of(),
                        List.of("BF"),
                        List.of(),
                        List.of(),
                        List.of(),
                        remarks,
                        List.of(
                                new SanctionsProgram(
                                        "BF-LEGISLATIVE-ASSEMBLY",
                                        ROLE,
                                        ListSource.BF_LEGISLATIVE_ASSEMBLY)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (photo != null) {
            entity =
                    entity.withImages(
                            List.of(
                                    new EntityImage(
                                            photo,
                                            null,
                                            DEFAULT_URL,
                                            "Assemblée législative du peuple du Burkina Faso",
                                            null)));
        }
        entities.add(entity);
    }

    private static NameInfo alias(String fullName) {
        return new NameInfo(
                fullName,
                null,
                null,
                null,
                null,
                NameType.AKA,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }
}
