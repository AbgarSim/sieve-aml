package dev.sieve.ingest.cacommons;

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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Fetches the current Members of Parliament of Canada's House of Commons from the House's member
 * search export, as politically exposed persons.
 *
 * <p>The House of Commons answers {@code /Members/en/search/XML} with one {@code
 * MemberOfParliament} element per sitting member: person id, honorific, first and last name,
 * constituency, province or territory, caucus and the start of the current mandate. Ids are {@code
 * ca-mp-} plus the person id. Tagged {@link RiskTopic#PEP}, so the public site does not publish
 * these records.
 *
 * @see <a href="https://www.ourcommons.ca/Members/en/search">House of Commons members</a>
 */
public final class CaHouseOfCommonsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.ourcommons.ca/Members/en/search/XML";

    /** Creates a provider that reads the House of Commons member export. */
    public CaHouseOfCommonsProvider() {
        super(ListSource.CA_HOUSE_OF_COMMONS, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the member export
     * @param httpClient the HTTP client to use
     */
    public CaHouseOfCommonsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CA_HOUSE_OF_COMMONS,
                uri,
                "application/xml",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new ByteArrayInputStream(body));
    }

    /**
     * Builds the entities from the member export.
     *
     * @param xml the export
     * @return one entity per sitting member
     */
    static List<SanctionedEntity> parse(InputStream xml) {
        List<Map<String, String>> members = new ArrayList<>();
        try {
            XMLInputFactory factory = XMLInputFactory.newInstance();
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            XMLStreamReader r = factory.createXMLStreamReader(xml);
            Map<String, String> m = null;
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String el = r.getLocalName();
                    if ("MemberOfParliament".equals(el)) {
                        m = new HashMap<>();
                    } else if (m != null) {
                        m.put(el, r.getElementText().strip());
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT
                        && "MemberOfParliament".equals(r.getLocalName())
                        && m != null) {
                    members.add(m);
                    m = null;
                }
            }
        } catch (XMLStreamException e) {
            throw new ListIngestionException(
                    "Failed to parse the House of Commons member export: " + e.getMessage(),
                    ListSource.CA_HOUSE_OF_COMMONS,
                    e);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map<String, String> member : members) {
            String id = value(member, "PersonId");
            String first = value(member, "PersonOfficialFirstName");
            String last = value(member, "PersonOfficialLastName");
            if (id == null || first == null || last == null || !seen.add(id)) {
                continue;
            }
            String full = first + " " + last;
            List<NameInfo> aliases = new ArrayList<>();
            String honorific = value(member, "PersonShortHonorific");
            if (honorific != null) {
                aliases.add(name(honorific + " " + full, first, last, honorific, NameType.AKA));
            }
            StringBuilder role = new StringBuilder("Member of the House of Commons of Canada");
            String riding = value(member, "ConstituencyName");
            String province = value(member, "ConstituencyProvinceTerritoryName");
            if (riding != null) {
                role.append(" for ").append(riding);
                if (province != null) {
                    role.append(" (").append(province).append(')');
                }
            }
            String caucus = value(member, "CaucusShortName");
            if (caucus != null) {
                role.append("; caucus: ").append(caucus);
            }
            LocalDate since = date(value(member, "FromDateTime"));
            if (since != null) {
                role.append("; since ").append(since);
            }
            entities.add(
                    new SanctionedEntity(
                            "ca-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.CA_HOUSE_OF_COMMONS,
                            name(full, first, last, null, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("CA"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CA-HOUSE-OF-COMMONS",
                                            "Member of the House of Commons of Canada",
                                            ListSource.CA_HOUSE_OF_COMMONS)),
                            since == null ? null : since.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "House of Commons export held no members; the format changed",
                    ListSource.CA_HOUSE_OF_COMMONS);
        }
        return entities;
    }

    private static NameInfo name(
            String full, String given, String family, String title, NameType type) {
        return new NameInfo(
                full, given, family, null, title, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static String value(Map<String, String> m, String key) {
        String v = m.get(key);
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
