package dev.sieve.ingest.ltseimas;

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
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Fetches the members of the current Seimas of the Republic of Lithuania from the Seimas open data
 * service, as politically exposed persons.
 *
 * <p>The service {@code p2b.ad_seimo_nariai} answers XML with every member of the current term:
 * person id, given and family name, gender, nominating party, how they were elected and the start
 * and, for members who left, the end of the mandate. Ids are {@code lt-mp-} plus the person id.
 * Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.lrs.lt/sip/portal.show?p_r=37067">Seimas open data</a>
 */
public final class LtSeimasProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://apps.lrs.lt/sip/p2b.ad_seimo_nariai";

    /** Creates a provider that reads the Seimas open data service. */
    public LtSeimasProvider() {
        super(ListSource.LT_SEIMAS, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members service
     * @param httpClient the HTTP client to use
     */
    public LtSeimasProvider(URI uri, HttpClient httpClient) {
        super(ListSource.LT_SEIMAS, uri, "application/xml", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new ByteArrayInputStream(body));
    }

    /**
     * Builds the entities from the members XML.
     *
     * @param in the XML
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(InputStream in) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        try {
            XMLStreamReader r = factory.createXMLStreamReader(in, "UTF-8");
            while (r.hasNext()) {
                if (r.next() == XMLStreamConstants.START_ELEMENT
                        && "SeimoNarys".equals(r.getLocalName())) {
                    SanctionedEntity e = member(r);
                    if (e != null && seen.add(e.id())) {
                        entities.add(e);
                    }
                }
            }
        } catch (XMLStreamException e) {
            throw new ListIngestionException(
                    "Failed to parse Seimas XML: " + e.getMessage(), ListSource.LT_SEIMAS, e);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Seimas open data answered no members; the service changed",
                    ListSource.LT_SEIMAS);
        }
        return entities;
    }

    private static SanctionedEntity member(XMLStreamReader r) {
        String id = attr(r, "asmens_id");
        String given = attr(r, "vardas");
        String family = attr(r, "pavardė");
        if (id == null || given == null || family == null) {
            return null;
        }
        LocalDate start = date(attr(r, "data_nuo"));
        LocalDate end = date(attr(r, "data_iki"));
        StringBuilder role = new StringBuilder("Member of the Seimas of the Republic of Lithuania");
        String elected = attr(r, "išrinkimo_būdas");
        if (elected != null) {
            role.append(" (").append(elected).append(')');
        }
        String party = attr(r, "iškėlusi_partija");
        if (party != null) {
            role.append("; nominated by: ").append(party);
        }
        if (start != null) {
            role.append("; since ").append(start);
        }
        if (end != null) {
            role.append("; until ").append(end);
        }
        SanctionedEntity entity =
                new SanctionedEntity(
                        "lt-mp-" + id,
                        EntityType.INDIVIDUAL,
                        ListSource.LT_SEIMAS,
                        new NameInfo(
                                given + " " + family,
                                given,
                                family,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("LT"),
                        List.of(),
                        List.of(),
                        List.of(),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "LT-SEIMAS",
                                        "Member of the Seimas of the Republic of Lithuania",
                                        ListSource.LT_SEIMAS)),
                        start == null ? null : start.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        String gender = attr(r, "lytis");
        if ("V".equals(gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("M".equals(gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    private static String attr(XMLStreamReader r, String name) {
        String v = r.getAttributeValue(null, name);
        if (v == null) {
            return null;
        }
        v = v.strip().replaceAll("\\s+", " ");
        return v.isEmpty() ? null : v;
    }

    private static LocalDate date(String s) {
        if (s == null || s.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
