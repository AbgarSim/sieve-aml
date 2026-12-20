package dev.sieve.ingest.hktfs;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.AbstractListProvider;
import dev.sieve.ingest.remarks.Deceased;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Fetches Hong Kong's lists of persons and entities subject to targeted financial sanctions under
 * regulations made under the United Nations Sanctions Ordinance (Cap. 537), published by the
 * Commerce and Economic Development Bureau (CEDB) on DATA.GOV.HK.
 *
 * <p>The bureau publishes one XML file per sanctions regime (Afghanistan, Central African Republic,
 * the DPRK, the Democratic Republic of the Congo, Haiti, ISIL and Al-Qaida, Libya, Somalia, South
 * Sudan, Sudan and Yemen), each in the field layout of the UN Security Council consolidated list.
 * The listings follow the Security Council's, but are Hong Kong's own publication with its own
 * update timing. The first file is the main download; the others are read while the request is
 * built, and all are parsed together.
 *
 * <p>Each {@code INDIVIDUAL} and {@code ENTITY} becomes one record with its aliases, addresses,
 * dates and places of birth, nationalities, identity documents, designation and the UN reference
 * number. Ids are {@code hk-tfs-} plus the UN reference number (such as {@code KPi.001}), or the
 * {@code DATAID} when there is none; a record that appears in two files is kept once. Records are
 * tagged {@link RiskTopic#SANCTION}.
 *
 * @see <a href="https://data.gov.hk/en-data/dataset/hk-cedb-cedb_hq-tfslists">DATA.GOV.HK: Lists of
 *     persons and entities subject to targeted financial sanctions</a>
 */
public final class HkCedbSanctionsProvider extends AbstractListProvider {

    private static final String DEFAULT_BASE = "https://www.cedb.gov.hk/datagovhk/TFSlists/";

    /** The regime files, in the order DATA.GOV.HK lists them. */
    static final List<String> FILES =
            List.of(
                    "afghanistan.xml",
                    "central_african_republic.xml",
                    "dprk.xml",
                    "drcongo.xml",
                    "haiti.xml",
                    "isil_and_al_qaida.xml",
                    "libya.xml",
                    "somalia.xml",
                    "south_sudan.xml",
                    "sudan.xml",
                    "yemen.xml");

    private static final String PROGRAM_NAME =
            "Hong Kong targeted financial sanctions (United Nations Sanctions Ordinance, Cap. 537): ";

    private final URI baseUri;

    /** The regime files after the first, downloaded while the request is built. */
    private volatile List<byte[]> otherFiles;

    /** Creates a provider that reads the bureau's files. */
    public HkCedbSanctionsProvider() {
        super(ListSource.HK_CEDB_SANCTIONS, URI.create(DEFAULT_BASE + FILES.get(0)), "*/*");
        this.baseUri = URI.create(DEFAULT_BASE);
    }

    /**
     * Creates a provider with a custom base URI and HTTP client (for testing).
     *
     * @param baseUri the directory that holds the regime files, ending in {@code /}
     * @param httpClient the HTTP client to use
     */
    public HkCedbSanctionsProvider(URI baseUri, HttpClient httpClient) {
        super(
                ListSource.HK_CEDB_SANCTIONS,
                baseUri.resolve(FILES.get(0)),
                "*/*",
                httpClient,
                Duration.ofSeconds(120));
        this.baseUri = baseUri;
    }

    @Override
    protected boolean rebuildOnRetry() {
        return true;
    }

    @Override
    protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
            throws IOException, InterruptedException {
        List<byte[]> bodies = new ArrayList<>();
        for (String file : FILES.subList(1, FILES.size())) {
            HttpResponse<byte[]> response =
                    client.send(
                            HttpRequest.newBuilder(baseUri.resolve(file))
                                    .timeout(Duration.ofSeconds(120))
                                    .header("Accept", "application/xml, */*")
                                    .header("User-Agent", "sieve-aml/1.0")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException(
                        "Hong Kong TFS list "
                                + file
                                + " failed [status="
                                + response.statusCode()
                                + "]");
            }
            bodies.add(response.body());
        }
        otherFiles = bodies;
        return builder.GET().build();
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<byte[]> others = otherFiles;
        if (others == null) {
            throw new ListIngestionException(
                    "Hong Kong TFS regime files were not downloaded", ListSource.HK_CEDB_SANCTIONS);
        }
        List<byte[]> files = new ArrayList<>();
        files.add(responseBody);
        files.addAll(others);
        return parse(files);
    }

    /**
     * Parses the regime files together, keeping a record that appears in two files once.
     *
     * @param files the XML files
     * @return every listed person and entity
     * @throws ListIngestionException if a file is not the expected XML
     */
    static List<SanctionedEntity> parse(List<byte[]> files) throws ListIngestionException {
        Map<String, SanctionedEntity> byId = new LinkedHashMap<>();
        Instant now = Instant.now();
        for (byte[] file : files) {
            Element root = read(file).getDocumentElement();
            NodeList people = root.getElementsByTagName("INDIVIDUAL");
            for (int i = 0; i < people.getLength(); i++) {
                SanctionedEntity e = toEntity((Element) people.item(i), true, now);
                if (e != null) {
                    byId.putIfAbsent(e.id(), e);
                }
            }
            NodeList entities = root.getElementsByTagName("ENTITY");
            for (int i = 0; i < entities.getLength(); i++) {
                SanctionedEntity e = toEntity((Element) entities.item(i), false, now);
                if (e != null) {
                    byId.putIfAbsent(e.id(), e);
                }
            }
        }
        return new ArrayList<>(byId.values());
    }

    private static Document read(byte[] file) throws ListIngestionException {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(file));
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Failed to read a Hong Kong TFS XML file: " + e.getMessage(),
                    ListSource.HK_CEDB_SANCTIONS,
                    e);
        }
        if (!"CONSOLIDATED_LIST".equals(doc.getDocumentElement().getTagName())) {
            throw new ListIngestionException(
                    "Hong Kong TFS file has no CONSOLIDATED_LIST root; the format changed",
                    ListSource.HK_CEDB_SANCTIONS);
        }
        return doc;
    }

    private static SanctionedEntity toEntity(Element record, boolean person, Instant now) {
        String dataId = text(record, "DATAID");
        String first = text(record, "FIRST_NAME");
        String second = text(record, "SECOND_NAME");
        String third = text(record, "THIRD_NAME");
        String fourth = text(record, "FOURTH_NAME");
        String full = join(" ", first, second, third, fourth);
        String reference = text(record, "REFERENCE_NUMBER");
        if (full == null || (dataId == null && reference == null)) {
            return null;
        }
        String prefix = person ? "INDIVIDUAL_" : "ENTITY_";
        List<String> titles = values(record, "TITLE");

        NameInfo primary =
                new NameInfo(
                        full,
                        person ? first : null,
                        person ? second : null,
                        person ? join(" ", third, fourth) : null,
                        titles.isEmpty() ? null : String.join(", ", titles),
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);

        Set<String> seen = new LinkedHashSet<>();
        seen.add(full.toLowerCase(Locale.ROOT));
        List<NameInfo> aliases = new ArrayList<>();
        for (Element alias : children(record, prefix + "ALIAS")) {
            String name = text(alias, "ALIAS_NAME");
            if (name == null || !seen.add(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String quality = text(alias, "QUALITY");
            aliases.add(
                    new NameInfo(
                            name,
                            null,
                            null,
                            null,
                            null,
                            "f.k.a.".equalsIgnoreCase(quality) ? NameType.FKA : NameType.AKA,
                            "Low".equalsIgnoreCase(quality)
                                    ? NameStrength.WEAK
                                    : NameStrength.STRONG,
                            ScriptType.LATIN));
        }
        String original = text(record, "NAME_ORIGINAL_SCRIPT");
        if (original != null && seen.add(original.toLowerCase(Locale.ROOT))) {
            aliases.add(
                    new NameInfo(
                            original,
                            null,
                            null,
                            null,
                            null,
                            NameType.AKA,
                            NameStrength.STRONG,
                            null));
        }

        List<Address> addresses = new ArrayList<>();
        for (Element a : children(record, prefix + "ADDRESS")) {
            String street = text(a, "STREET");
            String city = text(a, "CITY");
            String state = text(a, "STATE_PROVINCE");
            String zip = text(a, "ZIP_CODE");
            String country = text(a, "COUNTRY");
            String whole = join(", ", street, city, state, zip, country);
            if (whole != null) {
                addresses.add(new Address(street, city, state, zip, country, whole));
            }
        }

        List<Identifier> identifiers = new ArrayList<>();
        for (Element d : children(record, "INDIVIDUAL_DOCUMENT")) {
            String number = text(d, "NUMBER");
            if (number == null) {
                continue;
            }
            String country = text(d, "ISSUING_COUNTRY");
            identifiers.add(
                    new Identifier(
                            documentType(text(d, "TYPE_OF_DOCUMENT")),
                            number,
                            country != null ? country : text(d, "COUNTRY_OF_ISSUE"),
                            join("; ", text(d, "TYPE_OF_DOCUMENT"), text(d, "NOTE"))));
        }
        if (reference != null) {
            identifiers.add(
                    new Identifier(IdentifierType.OTHER, reference, null, "UN reference number"));
        }

        List<LocalDate> births = new ArrayList<>();
        for (Element b : children(record, "INDIVIDUAL_DATE_OF_BIRTH")) {
            LocalDate date = date(text(b, "DATE"));
            if (date == null) {
                String year = text(b, "YEAR");
                if (year == null) {
                    year = text(b, "FROM_YEAR");
                }
                date = year == null ? null : date(year + "-01-01");
            }
            if (date != null && !births.contains(date)) {
                births.add(date);
            }
        }
        List<String> places = new ArrayList<>();
        for (Element p : children(record, "INDIVIDUAL_PLACE_OF_BIRTH")) {
            String place =
                    join(", ", text(p, "CITY"), text(p, "STATE_PROVINCE"), text(p, "COUNTRY"));
            if (place != null && !places.contains(place)) {
                places.add(place);
            }
        }

        String regime = text(record, "UN_LIST_TYPE");
        List<SanctionsProgram> programs =
                regime == null
                        ? List.of()
                        : List.of(
                                new SanctionsProgram(
                                        "HK-" + regime,
                                        PROGRAM_NAME + regime,
                                        ListSource.HK_CEDB_SANCTIONS));

        String comments = text(record, "COMMENTS1");
        List<String> designations = values(record, "DESIGNATION");
        String remarks =
                join(
                        "\n",
                        designations.isEmpty()
                                ? null
                                : "Designation: " + String.join("; ", designations),
                        comments);

        LocalDate listed = date(text(record, "LISTED_ON"));
        LocalDate updated = null;
        for (String value : values(record, "LAST_DAY_UPDATED")) {
            LocalDate d = date(value);
            if (d != null && (updated == null || d.isAfter(updated))) {
                updated = d;
            }
        }

        List<String> nationalities = values(record, "NATIONALITY");
        String key = reference != null ? reference : dataId;
        SanctionedEntity entity =
                new SanctionedEntity(
                        "hk-tfs-" + key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.-]", ""),
                        person ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                        ListSource.HK_CEDB_SANCTIONS,
                        primary,
                        aliases,
                        addresses,
                        identifiers,
                        nationalities,
                        List.of(),
                        births,
                        places,
                        remarks,
                        programs,
                        instant(listed),
                        updated != null ? instant(updated) : now,
                        Set.of(RiskTopic.SANCTION),
                        List.of());
        if (!person) {
            return entity;
        }
        return entity.withGender(Gender.parse(text(record, "GENDER")).orElse(null))
                .withDeceased(Deceased.statedIn(comments));
    }

    private static IdentifierType documentType(String type) {
        if (type == null) {
            return IdentifierType.OTHER;
        }
        String lower = type.toLowerCase(Locale.ROOT);
        if (lower.contains("passport")) {
            return IdentifierType.PASSPORT;
        }
        if (lower.contains("national identification") || lower.contains("national id")) {
            return IdentifierType.NATIONAL_ID;
        }
        return IdentifierType.OTHER;
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> result = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element e && e.getTagName().equals(tag)) {
                result.add(e);
            }
        }
        return result;
    }

    /** The non-blank {@code VALUE}s of a container such as {@code NATIONALITY}. */
    private static List<String> values(Element parent, String tag) {
        List<String> values = new ArrayList<>();
        for (Element container : children(parent, tag)) {
            for (Element value : children(container, "VALUE")) {
                String text = clean(value.getTextContent());
                if (text != null && !values.contains(text)) {
                    values.add(text);
                }
            }
        }
        return values;
    }

    private static String text(Element parent, String tag) {
        for (Element e : children(parent, tag)) {
            return clean(e.getTextContent());
        }
        return null;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String text = value.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return text.isEmpty() ? null : text;
    }

    private static String join(String separator, String... parts) {
        StringJoiner joiner = new StringJoiner(separator);
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                joiner.add(part.strip());
            }
        }
        return joiner.length() == 0 ? null : joiner.toString();
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Instant instant(LocalDate date) {
        return date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
