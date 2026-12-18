package dev.sieve.ingest.clcamara;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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
 * Fetches the deputies of the current period of Chile's Chamber of Deputies from the Chamber's open
 * data web service, as politically exposed persons.
 *
 * <p>The service {@code retornarDiputadosPeriodoActual} answers XML with every deputy of the
 * current period: given names, paternal and maternal family names, date of birth, sex, party
 * memberships and district. Ids are {@code cl-dip-} plus the Chamber's deputy id. Tagged {@link
 * RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://opendata.camara.cl/">Cámara de Diputadas y Diputados open data</a>
 */
public final class ClCamaraProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://opendata.camara.cl/camaradiputados/WServices/WSDiputado.asmx/"
                    + "retornarDiputadosPeriodoActual";
    private static final String NS = "http://opendata.camara.cl/camaradiputados/v1";

    /** Creates a provider that reads the Chamber's open data web service. */
    public ClCamaraProvider() {
        super(ListSource.CL_CAMARA, URI.create(DEFAULT_URL), "text/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the deputies service
     * @param httpClient the HTTP client to use
     */
    public ClCamaraProvider(URI uri, HttpClient httpClient) {
        super(ListSource.CL_CAMARA, uri, "text/xml", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, LocalDate.now());
    }

    /**
     * Builds the entities from the deputies XML.
     *
     * @param body the XML
     * @param today the day whose party membership is reported
     * @return one entity per deputy
     */
    static List<SanctionedEntity> parse(byte[] body, LocalDate today) {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(body));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read the Chamber of Deputies XML: " + e.getMessage(),
                    ListSource.CL_CAMARA,
                    e);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        NodeList periods = doc.getElementsByTagNameNS(NS, "DiputadoPeriodo");
        for (int i = 0; i < periods.getLength(); i++) {
            Element period = (Element) periods.item(i);
            Element d = child(period, "Diputado");
            if (d == null) {
                continue;
            }
            String id = text(d, "Id");
            String given = text(d, "Nombre");
            String paternal = text(d, "ApellidoPaterno");
            if (id == null || given == null || paternal == null || !seen.add(id)) {
                continue;
            }
            String maternal = text(d, "ApellidoMaterno");
            String middle = text(d, "Nombre2");
            String family = maternal == null ? paternal : paternal + " " + maternal;
            List<NameInfo> aliases = new ArrayList<>();
            if (middle != null) {
                aliases.add(
                        name(
                                given + " " + middle + " " + family,
                                given,
                                family,
                                middle,
                                NameType.AKA));
            }
            LocalDate born = date(text(d, "FechaNacimiento"));
            StringBuilder role = new StringBuilder("Member of the Chamber of Deputies of Chile");
            Element district = child(period, "Distrito");
            String number = district == null ? null : text(district, "Numero");
            if (number != null) {
                role.append(" for district ").append(number);
            }
            String party = party(d, today);
            if (party != null) {
                role.append("; party: ").append(party);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "cl-dip-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.CL_CAMARA,
                            name(given + " " + family, given, family, null, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("CL"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CL-CAMARA",
                                            "Member of the Chamber of Deputies of Chile",
                                            ListSource.CL_CAMARA)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            Element sex = child(d, "Sexo");
            String sexValue = sex == null ? "" : sex.getAttribute("Valor");
            entities.add(
                    "1".equals(sexValue)
                            ? entity.withGender(Gender.MALE)
                            : "0".equals(sexValue) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber of Deputies web service answered no deputies; the service changed",
                    ListSource.CL_CAMARA);
        }
        return entities;
    }

    /** The party of the membership that covers {@code today}, else of the latest one. */
    private static String party(Element deputy, LocalDate today) {
        Element list = child(deputy, "Militancias");
        if (list == null) {
            return null;
        }
        String current = null;
        String latest = null;
        LocalDate latestStart = null;
        for (Node n = list.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element m) || !"Militancia".equals(m.getLocalName())) {
                continue;
            }
            Element p = child(m, "Partido");
            String name = p == null ? null : text(p, "Nombre");
            LocalDate from = date(text(m, "FechaInicio"));
            LocalDate to = date(text(m, "FechaTermino"));
            if (name == null) {
                continue;
            }
            if (from != null && !from.isAfter(today) && (to == null || !to.isBefore(today))) {
                current = name;
            }
            if (latestStart == null || (from != null && from.isAfter(latestStart))) {
                latest = name;
                latestStart = from;
            }
        }
        return current != null ? current : latest;
    }

    private static NameInfo name(
            String full, String given, String family, String middle, NameType type) {
        return new NameInfo(
                full, given, family, middle, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static Element child(Element parent, String local) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && local.equals(e.getLocalName())) {
                return e;
            }
        }
        return null;
    }

    private static String text(Element parent, String local) {
        Element e = child(parent, local);
        if (e == null) {
            return null;
        }
        String s = e.getTextContent().strip();
        return s.isEmpty() ? null : s;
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
