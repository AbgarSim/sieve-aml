package dev.sieve.ingest.tncnrd;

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
 * Fetches the members of Tunisia's National Council of Regions and Districts (المجلس الوطني للجهات
 * والأقاليم), the upper chamber of parliament, from the Council's list of members page, as
 * politically exposed persons.
 *
 * <p>The page carries one table with a row per member: name and surname in Arabic script, the
 * governorate (الولاية) and the district (الإقليم) the member sits for. Names, governorates and
 * districts are kept in Arabic as written. The page publishes no ids, so ids are {@code tn-cnrd-}
 * plus a hash of the name. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://www.cnrd.tn/?page_id=8051">المجلس الوطني للجهات والأقاليم, قائمة النواب</a>
 */
public final class TnCnrdProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.cnrd.tn/?page_id=8051";

    /** Creates a provider that reads the Council's list of members page. */
    public TnCnrdProvider() {
        super(ListSource.TN_CNRD, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the list of members page
     * @param httpClient the HTTP client to use
     */
    public TnCnrdProvider(URI uri, HttpClient httpClient) {
        super(ListSource.TN_CNRD, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the list of members page.
     *
     * @param html the page, decoded as UTF-8
     * @return one entity per member
     * @throws ListIngestionException if the page has no members table or no rows
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        StableIds ids = new StableIds("tn-cnrd-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<List<String>> table : HtmlTables.tables(html)) {
            if (table.isEmpty() || !HtmlTables.text(table.get(0).get(0)).startsWith("الاسم")) {
                continue;
            }
            for (List<String> row : table.subList(1, table.size())) {
                String name = HtmlTables.text(row.get(0));
                if (name.isEmpty()) {
                    continue;
                }
                StringBuilder role =
                        new StringBuilder(
                                "Member of the National Council of Regions and Districts"
                                        + " (Tunisia)");
                String governorate = row.size() > 1 ? HtmlTables.text(row.get(1)) : "";
                if (!governorate.isEmpty()) {
                    role.append("; governorate: ").append(governorate);
                }
                String district = row.size() > 2 ? HtmlTables.text(row.get(2)) : "";
                if (!district.isEmpty()) {
                    role.append("; district: ").append(district);
                }
                entities.add(entity(ids.next(name), name, role.toString()));
            }
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Council members page had no members table rows; the page changed",
                    ListSource.TN_CNRD);
        }
        return entities;
    }

    private static SanctionedEntity entity(String id, String name, String remarks) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.TN_CNRD,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.ARABIC),
                List.of(),
                List.of(),
                List.of(),
                List.of("TN"),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(
                        new SanctionsProgram(
                                "TN-CNRD",
                                "Member of the National Council of Regions and Districts of"
                                        + " Tunisia",
                                ListSource.TN_CNRD)),
                null,
                Instant.now(),
                Set.of(RiskTopic.PEP),
                List.of());
    }
}
