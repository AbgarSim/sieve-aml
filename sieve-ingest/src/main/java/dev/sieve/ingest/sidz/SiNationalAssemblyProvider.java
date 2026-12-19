package dev.sieve.ingest.sidz;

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
import java.time.Month;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Fetches the deputies of Slovenia's National Assembly (Državni zbor) from the Assembly's open data
 * file of persons and bodies ({@code SIF.XML}), as politically exposed persons.
 *
 * <p>The file lists the deputies ({@code OSEBA} with {@code OSEBA_JE_POSLANEC} 1) with name,
 * academic title, sex, a short biography that starts with the date and place of birth, and the
 * electoral district, then the bodies ({@code SUBJEKT_FUNKCIJA}) and the links between persons and
 * bodies ({@code POVEZAVA}); a link to a body of type {@code PS} gives the deputy group. The date
 * of birth is read from the Slovene biography ("Rojen 17. januarja 1971" or "Rojen 23. 9. 1962"),
 * else from the English one ("Born on 17 January 1971"). Ids are {@code si-dz-} plus the Assembly's
 * person code. Tagged {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.dz-rs.si/">Državni zbor Republike Slovenije</a>
 */
public final class SiNationalAssemblyProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://fotogalerija.dz-rs.si/datoteke/opendata/SIF.XML";
    private static final Pattern BORN_SL =
            Pattern.compile(
                    "Rojen[a]?:?\\s+(\\d{1,2})\\.\\s*(?:(\\d{1,2})\\.|(\\p{L}+))\\s*(\\d{4})");
    private static final Pattern BORN_EN =
            Pattern.compile("Born on (\\d{1,2}) (\\p{L}+)\\s*(\\d{4})");
    private static final List<String> SL_MONTHS =
            List.of(
                    "jan", "feb", "mar", "apr", "maj", "jun", "jul", "avg", "sep", "okt", "nov",
                    "dec");

    /** Creates a provider that reads the National Assembly's open data file. */
    public SiNationalAssemblyProvider() {
        super(ListSource.SI_DZ, URI.create(DEFAULT_URL), "application/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the open data file
     * @param httpClient the HTTP client to use
     */
    public SiNationalAssemblyProvider(URI uri, HttpClient httpClient) {
        super(ListSource.SI_DZ, uri, "application/xml", httpClient, Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body);
    }

    /**
     * Builds the entities from the open data file.
     *
     * @param body the XML
     * @return one entity per deputy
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
                    "Failed to read the National Assembly open data XML: " + e.getMessage(),
                    ListSource.SI_DZ,
                    e);
        }
        Map<String, String> groups = new HashMap<>();
        NodeList bodies = doc.getElementsByTagName("SUBJEKT_FUNKCIJA");
        for (int i = 0; i < bodies.getLength(); i++) {
            Element b = (Element) bodies.item(i);
            if ("PS".equals(text(b, "SUBJEKT_FUNKCIJA_TIP"))) {
                Element name = child(b, "SUBJEKT_FUNKCIJA_NAZIV");
                String english = name == null ? null : text(name, "AN");
                String group = english != null ? english : own(name);
                if (group != null) {
                    groups.put(text(b, "SUBJEKT_FUNKCIJA_SIFRA"), group);
                }
            }
        }
        Map<String, String> groupOf = new HashMap<>();
        NodeList links = doc.getElementsByTagName("POVEZAVA");
        for (int i = 0; i < links.getLength(); i++) {
            Element l = (Element) links.item(i);
            String group = groups.get(text(l, "SUBJEKTI_FUNKCIJA_SIFRA"));
            String person = text(l, "OSEBA_SIFRA");
            if (group != null && person != null) {
                groupOf.putIfAbsent(person, group);
            }
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        NodeList persons = doc.getElementsByTagName("OSEBA");
        for (int i = 0; i < persons.getLength(); i++) {
            Element p = (Element) persons.item(i);
            String id = text(p, "OSEBA_SIFRA");
            String given = text(p, "OSEBA_IME");
            String family = text(p, "OSEBA_PRIIMEK");
            if (id == null
                    || !"1".equals(text(p, "OSEBA_JE_POSLANEC"))
                    || (given == null && family == null)
                    || !seen.add(id)) {
                continue;
            }
            String full = given == null ? family : family == null ? given : given + " " + family;
            StringBuilder role = new StringBuilder("Member of the National Assembly of Slovenia");
            String district = text(p, "POSLANSKI_MANDAT_OKRAJ_NAZIV");
            if (district != null) {
                role.append(" for district ").append(district);
            }
            String group = groupOf.get(id);
            if (group != null) {
                role.append("; group: ").append(group);
            }
            LocalDate born = born(child(p, "OSEBA_OSEBNA_IZKAZNICA"));
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "si-dz-" + id,
                            EntityType.INDIVIDUAL,
                            ListSource.SI_DZ,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
                                    null,
                                    text(p, "OSEBA_AKADEMSKI_NAZIV"),
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("SI"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "SI-DZ",
                                            "Member of the National Assembly of Slovenia",
                                            ListSource.SI_DZ)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = text(p, "OSEBA_SPOL");
            entities.add(
                    "M".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "Z".equals(sex) ? entity.withGender(Gender.FEMALE) : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "National Assembly open data had no deputies; the file changed",
                    ListSource.SI_DZ);
        }
        return entities;
    }

    private static LocalDate born(Element bio) {
        if (bio == null) {
            return null;
        }
        String slovene = own(bio);
        if (slovene != null) {
            Matcher m = BORN_SL.matcher(slovene);
            if (m.find()) {
                int month;
                if (m.group(2) != null) {
                    month = Integer.parseInt(m.group(2));
                } else {
                    String name = m.group(3).toLowerCase(Locale.ROOT);
                    month = SL_MONTHS.indexOf(name.length() < 3 ? name : name.substring(0, 3)) + 1;
                }
                LocalDate d = date(m.group(4), month, m.group(1));
                if (d != null) {
                    return d;
                }
            }
        }
        String english = text(bio, "AN");
        if (english != null) {
            Matcher m = BORN_EN.matcher(english);
            if (m.find()) {
                for (Month month : Month.values()) {
                    if (month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).equals(m.group(2))) {
                        return date(m.group(3), month.getValue(), m.group(1));
                    }
                }
            }
        }
        return null;
    }

    private static LocalDate date(String year, int month, String day) {
        if (month < 1) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(year), month, Integer.parseInt(day));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static Element child(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    /** The element's own text, without the text of its children (the translations). */
    private static String own(Element e) {
        if (e == null) {
            return null;
        }
        StringBuilder s = new StringBuilder();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                s.append(n.getNodeValue());
            }
        }
        String t = s.toString().replaceAll("\\s+", " ").strip();
        return t.isEmpty() ? null : t;
    }

    private static String text(Element parent, String tag) {
        Element e = child(parent, tag);
        if (e == null) {
            return null;
        }
        String s = e.getTextContent().replaceAll("\\s+", " ").strip();
        return s.isEmpty() ? null : s;
    }
}
