package dev.sieve.ingest.debt;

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
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Fetches the members of the German Bundestag from the Bundestag's master data file (Stammdaten
 * aller Abgeordneten seit 1949), as politically exposed persons.
 *
 * <p>The Bundestag publishes {@code MdB-Stammdaten.zip}, which holds one XML file with every member
 * since 1949: id, name history, date and place of birth, date of death, gender, party and each
 * electoral term with its start and end dates. The provider keeps living members who sit in the
 * Bundestag now or left it less than five years ago, the period during which a former member still
 * counts as politically exposed in Sieve's other PEP sources. Ids are {@code de-mdb-} plus the
 * Bundestag's member id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://www.bundestag.de/services/opendata">Bundestag open data</a>
 */
public final class DeBundestagProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.bundestag.de/resource/blob/472878/MdB-Stammdaten.zip";
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int YEARS_AFTER_LEAVING = 5;

    /** Creates a provider that reads the Bundestag master data file. */
    public DeBundestagProvider() {
        super(ListSource.DE_BUNDESTAG, URI.create(DEFAULT_URL), "application/zip");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the master data ZIP
     * @param httpClient the HTTP client to use
     */
    public DeBundestagProvider(URI uri, HttpClient httpClient) {
        super(ListSource.DE_BUNDESTAG, uri, "application/zip", httpClient, Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(body))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                String name = e.getName().toUpperCase(Locale.ROOT);
                if (name.endsWith(".XML") && !name.contains("__MACOSX")) {
                    return parse(zip, LocalDate.now(ZoneOffset.UTC));
                }
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the Bundestag master data ZIP: " + e.getMessage(),
                    ListSource.DE_BUNDESTAG,
                    e);
        }
        throw new ListIngestionException(
                "Bundestag master data ZIP holds no XML file", ListSource.DE_BUNDESTAG);
    }

    /** One member while the XML is read. */
    private static final class Member {
        String id;
        String family;
        String given;
        String nobility;
        String prefix;
        String title;
        boolean currentName;
        String born;
        String birthPlace;
        String died;
        String gender;
        String party;
        final List<Map<String, String>> terms = new ArrayList<>();
    }

    /**
     * Builds the entities from the master data XML.
     *
     * @param xml the XML file
     * @param today the date the five-year window is measured from
     * @return one entity per member in office or within five years of leaving
     */
    static List<SanctionedEntity> parse(InputStream xml, LocalDate today) {
        List<SanctionedEntity> entities = new ArrayList<>();
        int members = 0;
        try {
            XMLInputFactory factory = XMLInputFactory.newInstance();
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            XMLStreamReader r = factory.createXMLStreamReader(xml);
            Member m = null;
            Map<String, String> term = null;
            boolean inName = false;
            Map<String, String> name = null;
            String parent = null;
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String el = r.getLocalName();
                    switch (el) {
                        case "MDB" -> m = new Member();
                        case "NAME" -> {
                            inName = true;
                            name = new HashMap<>();
                        }
                        case "WAHLPERIODE" -> term = new HashMap<>();
                        case "INSTITUTIONEN" -> parent = "INSTITUTIONEN";
                        default -> {
                            if (m != null && isLeaf(el)) {
                                String text = r.getElementText().strip();
                                if (inName) {
                                    name.put(el, text);
                                } else if (term != null && parent == null) {
                                    term.put(el, text);
                                } else if (term == null) {
                                    leaf(m, el, text);
                                }
                            }
                        }
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String el = r.getLocalName();
                    switch (el) {
                        case "NAME" -> {
                            inName = false;
                            if (m != null && name != null) {
                                takeName(m, name);
                            }
                        }
                        case "INSTITUTIONEN" -> parent = null;
                        case "WAHLPERIODE" -> {
                            if (m != null && term != null) {
                                m.terms.add(term);
                            }
                            term = null;
                        }
                        case "MDB" -> {
                            members++;
                            SanctionedEntity e = m == null ? null : entity(m, today);
                            if (e != null) {
                                entities.add(e);
                            }
                            m = null;
                        }
                        default -> {}
                    }
                }
            }
        } catch (XMLStreamException e) {
            throw new ListIngestionException(
                    "Failed to parse the Bundestag master data XML: " + e.getMessage(),
                    ListSource.DE_BUNDESTAG,
                    e);
        }
        if (members == 0 || entities.isEmpty()) {
            throw new ListIngestionException(
                    "Bundestag master data held no current members; the format changed",
                    ListSource.DE_BUNDESTAG);
        }
        return entities;
    }

    private static boolean isLeaf(String el) {
        return !Set.of("DOCUMENT", "NAMEN", "BIOGRAFISCHE_ANGABEN", "WAHLPERIODEN", "INSTITUTION")
                .contains(el);
    }

    private static void leaf(Member m, String el, String text) {
        String v = text.isEmpty() ? null : text;
        switch (el) {
            case "ID" -> m.id = v;
            case "GEBURTSDATUM" -> m.born = v;
            case "GEBURTSORT" -> m.birthPlace = v;
            case "STERBEDATUM" -> m.died = v;
            case "GESCHLECHT" -> m.gender = v;
            case "PARTEI_KURZ" -> m.party = v;
            default -> {}
        }
    }

    private static void takeName(Member m, Map<String, String> name) {
        boolean current = blank(name.get("HISTORIE_BIS"));
        if (m.family != null && m.currentName && !current) {
            return;
        }
        m.family = name.get("NACHNAME");
        m.given = name.get("VORNAME");
        m.nobility = name.get("ADEL");
        m.prefix = name.get("PRAEFIX");
        m.title = name.get("AKAD_TITEL");
        m.currentName = current;
    }

    private static SanctionedEntity entity(Member m, LocalDate today) {
        if (m.id == null || blank(m.family) || blank(m.given) || !blank(m.died)) {
            return null;
        }
        Map<String, String> latest = null;
        LocalDate latestStart = null;
        for (Map<String, String> t : m.terms) {
            LocalDate start = date(t.get("MDBWP_VON"));
            if (latest == null
                    || (start != null && (latestStart == null || start.isAfter(latestStart)))) {
                latest = t;
                latestStart = start;
            }
        }
        if (latest == null) {
            return null;
        }
        LocalDate end = date(latest.get("MDBWP_BIS"));
        boolean sitting = end == null;
        if (!sitting && end.plusYears(YEARS_AFTER_LEAVING).isBefore(today)) {
            return null;
        }
        StringBuilder full = new StringBuilder(m.given.strip());
        for (String part : new String[] {m.nobility, m.prefix, m.family}) {
            if (!blank(part)) {
                full.append(' ').append(part.strip());
            }
        }
        List<NameInfo> aliases = new ArrayList<>();
        if (!blank(m.title)) {
            aliases.add(name(m.title.strip() + " " + full, m, NameType.AKA));
        }
        StringBuilder role =
                new StringBuilder(
                        sitting
                                ? "Member of the German Bundestag"
                                : "Former member of the German Bundestag");
        String wp = latest.get("WP");
        if (!blank(wp)) {
            role.append(" (").append(wp).append(". Wahlperiode");
            if (!sitting) {
                role.append(", until ").append(end);
            }
            role.append(')');
        }
        String mandate = latest.get("MANDATSART");
        if (!blank(mandate)) {
            role.append("; ").append(mandate);
        }
        if (!blank(m.party)) {
            role.append("; party: ").append(m.party);
        }
        LocalDate born = date(m.born);
        SanctionedEntity entity =
                new SanctionedEntity(
                        "de-mdb-" + m.id,
                        EntityType.INDIVIDUAL,
                        ListSource.DE_BUNDESTAG,
                        name(full.toString(), m, NameType.PRIMARY),
                        aliases,
                        List.of(),
                        List.of(),
                        List.of("DE"),
                        List.of(),
                        born == null ? List.of() : List.of(born),
                        blank(m.birthPlace) ? List.of() : List.of(m.birthPlace.strip()),
                        role.toString(),
                        List.of(
                                new SanctionsProgram(
                                        "DE-BUNDESTAG",
                                        "Member of the German Bundestag",
                                        ListSource.DE_BUNDESTAG)),
                        latestStart == null
                                ? null
                                : latestStart.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.PEP),
                        List.of());
        if ("männlich".equalsIgnoreCase(m.gender)) {
            return entity.withGender(Gender.MALE);
        }
        if ("weiblich".equalsIgnoreCase(m.gender)) {
            return entity.withGender(Gender.FEMALE);
        }
        return entity;
    }

    private static NameInfo name(String full, Member m, NameType type) {
        return new NameInfo(
                full,
                m.given,
                m.family,
                null,
                type == NameType.AKA ? m.title : null,
                type,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static LocalDate date(String value) {
        if (blank(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip(), DMY);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
