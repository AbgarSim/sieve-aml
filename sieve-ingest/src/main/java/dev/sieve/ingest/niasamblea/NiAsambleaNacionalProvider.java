package dev.sieve.ingest.niasamblea;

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
import dev.sieve.ingest.HtmlTables;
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
 * Fetches the deputies of Nicaragua's National Assembly from the Assembly's legislative information
 * system, as politically exposed persons.
 *
 * <p>The page ({@code Tablas Generales.nsf/Main.xsp}) opens on the view of deputies in office
 * ("Diputado en Funciones"): one grid row per deputy with a photo and the name, linked to the
 * deputy's record. The grid's rows sit inside an outer layout table, so they are matched directly
 * rather than through {@link HtmlTables#tables}. Only the name and the record's document id are
 * read; the page gives no party or constituency, and its photos are served over plain HTTP, so they
 * are not kept. Ids are {@code ni-an-} plus the document id. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://www.asamblea.gob.ni/">Asamblea Nacional de Nicaragua</a>
 */
public final class NiAsambleaNacionalProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "http://legislacion.asamblea.gob.ni/Tablas%20Generales.nsf/Main.xsp";
    private static final Pattern DEPUTY =
            Pattern.compile(
                    "<a\\b[^>]*href=\"[^\"]*InfoDiputado\\.xsp\\?documentId=([0-9A-Fa-f]+)[^\"]*\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL);

    /** Creates a provider that reads the Assembly's deputies in office view. */
    public NiAsambleaNacionalProvider() {
        super(ListSource.NI_ASAMBLEA_NACIONAL, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies page
     * @param httpClient the HTTP client to use
     */
    public NiAsambleaNacionalProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.NI_ASAMBLEA_NACIONAL,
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
     * Builds the entities from the deputies page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per deputy
     * @throws ListIngestionException if the page links to no deputy records
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        Matcher m = DEPUTY.matcher(html);
        while (m.find()) {
            String id = m.group(1).toUpperCase(Locale.ROOT);
            String name = HtmlTables.text(m.group(2));
            if (name.isEmpty() || !seen.add(id)) {
                continue;
            }
            entities.add(entity(id, name));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly page linked to no deputies; the page changed",
                    ListSource.NI_ASAMBLEA_NACIONAL);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name) {
        return new SanctionedEntity(
                "ni-an-" + id,
                EntityType.INDIVIDUAL,
                ListSource.NI_ASAMBLEA_NACIONAL,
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
                List.of("NI"),
                List.of(),
                List.of(),
                List.of(),
                "Deputy in office, National Assembly of Nicaragua",
                List.of(
                        new SanctionsProgram(
                                "NI-ASAMBLEA-NACIONAL",
                                "Member of the National Assembly of Nicaragua",
                                ListSource.NI_ASAMBLEA_NACIONAL)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }
}
