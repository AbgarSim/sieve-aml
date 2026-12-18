package dev.sieve.ingest.isalthingi;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
 * Fetches the members of Iceland's parliament, the Althingi, from the Althingi's open XML service,
 * as politically exposed persons.
 *
 * <p>The service {@code /altext/xml/thingmenn/?dagur=d.M.yyyy} lists everyone seated on that day,
 * substitutes sitting in place of a member included, with date of birth. Ids are {@code is-mp-}
 * plus the Althingi's member number. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://www.althingi.is/altext/xml/">Althingi XML service</a>
 */
public final class IsAlthingiProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.althingi.is/altext/xml/thingmenn/";

    /** Creates a provider that reads the Althingi XML service. */
    public IsAlthingiProvider() {
        super(ListSource.IS_ALTHINGI, URI.create(DEFAULT_URL), "text/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the members service, ending in {@code /thingmenn/}
     * @param httpClient the HTTP client to use
     */
    public IsAlthingiProvider(URI uri, HttpClient httpClient) {
        super(ListSource.IS_ALTHINGI, uri, "text/xml", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String day = today.getDayOfMonth() + "." + today.getMonthValue() + "." + today.getYear();
        return builder.uri(sourceUri().resolve("?dagur=" + day)).GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body);
    }

    /**
     * Builds the entities from the members XML.
     *
     * @param body the XML
     * @return one entity per member
     */
    static List<SanctionedEntity> parse(byte[] body) {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(body));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Althingi members XML: " + e.getMessage(),
                    ListSource.IS_ALTHINGI,
                    e);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        NodeList members = doc.getElementsByTagName("þingmaður");
        for (int i = 0; i < members.getLength(); i++) {
            Element m = (Element) members.item(i);
            String id = m.getAttribute("id").strip();
            String name = text(m, "nafn");
            if (id.isEmpty() || name == null || !seen.add(id)) {
                continue;
            }
            LocalDate born = date(text(m, "fæðingardagur"));
            String kind = text(m, "tegund");
            String role =
                    kind != null && kind.startsWith("vara")
                            ? "Member of the Althingi of Iceland (substitute in office)"
                            : "Member of the Althingi of Iceland";
            entities.add(
                    new SanctionedEntity(
                            "is-mp-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.IS_ALTHINGI,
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
                            List.of("IS"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role,
                            List.of(
                                    new SanctionsProgram(
                                            "IS-ALTHINGI",
                                            "Member of the Althingi of Iceland",
                                            ListSource.IS_ALTHINGI)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Althingi XML had no members; the service changed", ListSource.IS_ALTHINGI);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String text(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) {
                String s = e.getTextContent().strip();
                return s.isEmpty() ? null : s;
            }
        }
        return null;
    }
}
