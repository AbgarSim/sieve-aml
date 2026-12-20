package dev.sieve.ingest.beflemish;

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
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Fetches the current members of the Flemish Parliament from the Parliament's open data service, as
 * politically exposed persons.
 *
 * <p>The service {@code vv/huidige/perkieskring} answers XML with every sitting member grouped by
 * electoral district ({@code kieskring}): the Parliament's person id, given and family name,
 * political group ({@code fractie}), district, whether the member also sits in the Belgian Senate
 * as a community senator ({@code deelstaatsenator}) and a photo. Ids are {@code be-vlp-} plus the
 * Parliament's person id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="http://ws.vlpar.be/e/opendata/vv/huidige/perkieskring">Flemish Parliament open
 *     data, current members by district</a>
 */
public final class BeFlemishParliamentProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "http://ws.vlpar.be/e/opendata/vv/huidige/perkieskring";
    private static final String ROLE = "Member of the Flemish Parliament";

    /** Creates a provider that reads the Flemish Parliament open data service. */
    public BeFlemishParliamentProvider() {
        super(ListSource.BE_FLEMISH_PARLIAMENT, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members service
     * @param httpClient the HTTP client to use
     */
    public BeFlemishParliamentProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.BE_FLEMISH_PARLIAMENT,
                uri,
                "application/xml",
                httpClient,
                Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body);
    }

    /**
     * Builds the entities from the members XML.
     *
     * @param body the XML
     * @return one entity per member, each once
     * @throws ListIngestionException if the XML cannot be read or lists no members
     */
    static List<SanctionedEntity> parse(byte[] body) throws ListIngestionException {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(body));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to parse Flemish Parliament XML: " + e.getMessage(),
                    ListSource.BE_FLEMISH_PARLIAMENT,
                    e);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        NodeList members = doc.getElementsByTagName("volksvertegenwoordiger");
        for (int i = 0; i < members.getLength(); i++) {
            Element m = (Element) members.item(i);
            String id = m.getAttribute("id").strip();
            String given = child(m, "voornaam");
            String family = child(m, "naam");
            if (id.isEmpty() || given == null || family == null || !seen.add(id)) {
                continue;
            }
            StringBuilder role = new StringBuilder(ROLE);
            String district = child(m, "kieskring");
            if (district != null) {
                role.append(" for ").append(district);
            }
            Element group = childElement(m, "fractie");
            String party = group == null ? null : child(group, "naam");
            if (party != null) {
                role.append("; group: ").append(party);
            }
            if ("true".equalsIgnoreCase(child(m, "deelstaatsenator"))) {
                role.append("; community senator");
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "be-vlp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.BE_FLEMISH_PARLIAMENT,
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
                            List.of("BE"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "BE-FLEMISH-PARLIAMENT",
                                            ROLE,
                                            ListSource.BE_FLEMISH_PARLIAMENT)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String photo = child(m, "fotowebpath");
            if (photo != null && photo.startsWith("https://")) {
                entity =
                        entity.withImages(
                                List.of(
                                        new EntityImage(
                                                photo,
                                                null,
                                                DEFAULT_URL,
                                                "Flemish Parliament",
                                                null)));
            }
            entities.add(entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Flemish Parliament service listed no members; the service changed",
                    ListSource.BE_FLEMISH_PARLIAMENT);
        }
        return entities;
    }

    private static Element childElement(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && name.equals(e.getTagName())) {
                return e;
            }
        }
        return null;
    }

    private static String child(Element parent, String name) {
        Element e = childElement(parent, name);
        if (e == null) {
            return null;
        }
        String s = e.getTextContent().strip();
        return s.isEmpty() ? null : s;
    }
}
