package dev.sieve.ingest.essenado;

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
import dev.sieve.ingest.StableIds;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Fetches the sitting members of Spain's Senate (Senado) from the Senate's open data file of the
 * current chamber's seats, as politically exposed persons.
 *
 * <p>The file ({@code ficopendataservlet?tipoFich=20}, "composición del hemiciclo de la legislatura
 * actual") gives one {@code escaño} per senator with given names and family names in capitals,
 * party, sex, the date of election or designation, and either the constituency (elected senators)
 * or the autonomous community that designated the senator. It publishes no person id and no date of
 * birth. Ids are {@code es-sen-} plus a hash of the names. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a
 *     href="https://www.senado.es/web/relacionesciudadanos/datosabiertos/catalogodatos/index.html">Senado,
 *     open data catalogue</a>
 */
public final class EsSenadoProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.senado.es/web/ficopendataservlet?tipoFich=20";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yy");

    /** Creates a provider that reads the Senate's open data file of the current seats. */
    public EsSenadoProvider() {
        super(ListSource.ES_SENADO, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the seats file
     * @param httpClient the HTTP client to use
     */
    public EsSenadoProvider(URI uri, HttpClient httpClient) {
        super(ListSource.ES_SENADO, uri, "application/xml", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body);
    }

    /**
     * Builds the entities from the seats file.
     *
     * @param body the XML
     * @return one entity per senator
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
                    "Failed to read the Senate seats XML: " + e.getMessage(),
                    ListSource.ES_SENADO,
                    e);
        }
        StableIds ids = new StableIds("es-sen-");
        List<SanctionedEntity> entities = new ArrayList<>();
        NodeList seats = doc.getElementsByTagName("escaño");
        for (int i = 0; i < seats.getLength(); i++) {
            Element s = (Element) seats.item(i);
            String given = text(s, "nombre");
            String family = text(s, "apellidos");
            if (given == null && family == null) {
                continue;
            }
            String full = given == null ? family : family == null ? given : given + " " + family;
            StringBuilder role = new StringBuilder("Member of the Senate of Spain");
            String constituency = text(s, "circunscripción");
            String community = text(s, "comunidad_autónoma");
            if (constituency != null) {
                role.append(" elected for ").append(constituency);
            } else if (community != null) {
                role.append(" designated by ").append(community);
            }
            String party = text(s, "partido_político");
            if (party != null) {
                role.append("; party: ").append(party);
            }
            LocalDate since = date(text(s, "fecha_designación"));
            if (since != null) {
                role.append("; since ").append(since);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            ids.next(given, family),
                            EntityType.INDIVIDUAL,
                            ListSource.ES_SENADO,
                            new NameInfo(
                                    full,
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
                            List.of("ES"),
                            List.of(),
                            List.of(),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "ES-SENADO",
                                            "Member of the Senate of Spain",
                                            ListSource.ES_SENADO)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(s, "sexo");
            entities.add(
                    "Hombre".equalsIgnoreCase(sex)
                            ? entity.withGender(Gender.MALE)
                            : "Mujer".equalsIgnoreCase(sex)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Senate seats file had no senators; the file changed", ListSource.ES_SENADO);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s, DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String text(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        if (list.getLength() == 0) {
            return null;
        }
        String s = list.item(0).getTextContent().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
