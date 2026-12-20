package dev.sieve.ingest.bjassemblee;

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
import dev.sieve.ingest.StableIds;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Fetches the deputies of Benin's National Assembly from the Assembly's list of deputies page, as
 * politically exposed persons.
 *
 * <p>The page carries one table with a single column, "Nom &amp; Prénoms", and a row per deputy.
 * Names are kept as written: surname in capitals first, then given names, with a married name after
 * "Epouse" or "Eps" where the page gives one. The page gives no party, constituency or photo. The
 * page publishes no ids, so ids are {@code bj-dep-} plus a hash of the name. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://assemblee-nationale.bj/">Assemblée Nationale du Bénin</a>
 */
public final class BjNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://assemblee-nationale.bj/index.php/depute/menu-liste-des-deputes/liste-des-deputes/";

    /** Creates a provider that reads the Assembly's list of deputies page. */
    public BjNationalAssemblyProvider() {
        super(ListSource.BJ_NATIONAL_ASSEMBLY, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of deputies page
     * @param httpClient the HTTP client to use
     */
    public BjNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BJ_NATIONAL_ASSEMBLY,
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
     * Builds the entities from the list of deputies page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per deputy
     * @throws ListIngestionException if the page has no deputies table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("bj-dep-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty() || !HtmlTables.text(table.get(0).get(0)).startsWith("Nom")) {
                continue;
            }
            for (List<String> row : table.subList(1, table.size())) {
                String name = HtmlTables.text(row.get(0));
                if (!name.isEmpty()) {
                    entities.add(entity(ids.next(name), name));
                }
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "List of deputies page had no deputies table rows; the page changed",
                    ListSource.BJ_NATIONAL_ASSEMBLY);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.BJ_NATIONAL_ASSEMBLY,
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
                List.of("BJ"),
                List.of(),
                List.of(),
                List.of(),
                "Deputy, National Assembly of Benin",
                List.of(
                        new SanctionsProgram(
                                "BJ-NATIONAL-ASSEMBLY",
                                "Member of the National Assembly of Benin",
                                ListSource.BJ_NATIONAL_ASSEMBLY)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }
}
