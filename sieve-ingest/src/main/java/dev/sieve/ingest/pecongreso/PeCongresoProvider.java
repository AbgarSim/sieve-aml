package dev.sieve.ingest.pecongreso;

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
 * Fetches the members of the Congress of the Republic of Peru from the Congress's members page, as
 * politically exposed persons.
 *
 * <p>The page ({@code /pagina/congresistas}) carries one table with a row for every member of the
 * parliamentary period selected by default in its filter (2021-2026 when the page was read),
 * sitting, suspended or replaced alike, with name, parliamentary group and photo. Names are kept as
 * written, surnames first. The email column is not read. The period is read from the filter and put
 * in the remarks. Ids are {@code pe-cong-} plus the Congress's member id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www3.congreso.gob.pe/pagina/congresistas">Congreso de la República del
 *     Perú, congresistas</a>
 */
public final class PeCongresoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www3.congreso.gob.pe/pagina/congresistas";
    private static final URI BASE = URI.create(DEFAULT_URL);
    private static final Pattern PERIOD =
            Pattern.compile(
                    "<select name='idRegistroPadre'.*?<option[^>]*selected[^>]*>([^<]+)</option>",
                    Pattern.DOTALL);
    private static final Pattern MEMBER_ID = Pattern.compile("[?&;]id=(\\d+)");
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*\\bsrc=\"([^\"]+)\"");

    /** Creates a provider that reads the Congress's members page. */
    public PeCongresoProvider() {
        super(ListSource.PE_CONGRESO, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members page
     * @param httpClient the HTTP client to use
     */
    public PeCongresoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.PE_CONGRESO, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the members page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per member
     * @throws ListIngestionException if the page has no members table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Matcher p = PERIOD.matcher(html);
        String period = p.find() ? HtmlTables.text(p.group(1)) : "";
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty()
                    || !HtmlTables.text(String.join(" ", table.get(0)))
                            .contains("Apellidos y Nombres")) {
                continue;
            }
            for (List<String> row : table.subList(1, table.size())) {
                if (row.size() < 3) {
                    continue;
                }
                Matcher id = MEMBER_ID.matcher(row.get(1));
                String name = HtmlTables.text(row.get(1));
                if (!id.find() || name.isEmpty() || !seen.add(id.group(1))) {
                    continue;
                }
                Matcher img = IMAGE.matcher(row.get(0));
                entities.add(
                        entity(
                                id.group(1),
                                name,
                                HtmlTables.text(row.get(2)),
                                period,
                                img.find() ? img.group(1) : null));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Congress members page had no members table rows; the page changed",
                    ListSource.PE_CONGRESO);
        }
        return entities;
    }

    private static SanctionedEntity entity(
            String id, String name, String group, String period, String image) {
        StringBuilder role = new StringBuilder("Member of the Congress of the Republic of Peru");
        if (!period.isEmpty()) {
            role.append("; period: ").append(period);
        }
        if (!group.isEmpty()) {
            role.append("; parliamentary group: ").append(group);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "pe-cong-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.PE_CONGRESO,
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
                        List.of("PE"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "PE-CONGRESO",
                                        "Member of the Congress of the Republic of Peru",
                                        ListSource.PE_CONGRESO)),
                        null,
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if (image != null && !image.isBlank()) {
            String url = resolve(image.strip());
            if (url.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                url,
                                                null,
                                                DEFAULT_URL,
                                                "Congreso de la República del Perú",
                                                null)));
            }
        }
        return entity;
    }

    private static String resolve(String path) {
        try {
            return BASE.resolve(path).toString();
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
