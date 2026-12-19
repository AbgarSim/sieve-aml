package dev.sieve.ingest.ua;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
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
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Fetches Ukraine's list of persons related to terrorist activity, kept by the State Financial
 * Monitoring Service (SFMS, Держфінмоніторинг).
 *
 * <p>The service publishes the whole list as one XML file ({@code BlackListFull.xml}), one {@code
 * acount-list} element per person or organisation with a number, the date of entry, the programme
 * it was listed under, names in several forms, dates and places of birth, citizenship, documents,
 * addresses and comments. Most records repeat the UN Security Council sanctions lists; those carry
 * a programme naming the Security Council ({@code РБ ООН}) and are left out, since {@link
 * ListSource#UN_CONSOLIDATED} already holds them. What remains is Ukraine's own designations:
 * terrorist organisations and groups recognised by Ukrainian courts and people convicted of
 * terrorist offences. Ids are {@code ua-sfms-} plus the record number.
 *
 * <p>Names come typed: {@code N} is the name as listed (Russian or Ukrainian for national entries),
 * {@code NE} its Latin transliteration, {@code NU} the Ukrainian form, and {@code PE} and {@code
 * PU} other names in Latin and Ukrainian. The Latin form becomes the primary name when there is
 * one. For organisations the birth date and place fields hold the founding date and place; they go
 * into the remarks rather than the birth fields.
 *
 * @see <a href="https://fiu.gov.ua/en/pages/dijalnist/protidija-terorizmu/perelik-teroristiv">SFMS:
 *     list of persons related to terrorist activity</a>
 */
public final class UaSfmsProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://fiu.gov.ua/assets/userfiles/Terror/BlackListFull.xml";

    private static final String PROGRAM = "UA-SFMS";

    /** The abbreviation of the UN Security Council (Рада Безпеки ООН) in programme names. */
    private static final String UN_MARK = "ООН";

    /** Creates a provider that reads the SFMS list. */
    public UaSfmsProvider() {
        super(ListSource.UA_SFMS, URI.create(DEFAULT_URL), "application/xml, text/xml");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the XML file to read
     * @param httpClient the HTTP client to use for requests
     */
    public UaSfmsProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.UA_SFMS,
                uri,
                "application/xml, text/xml",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] responseBody)
            throws ListIngestionException {
        List<SanctionedEntity> entities = new ArrayList<>();
        int records = 0;
        try {
            XMLInputFactory factory = XMLInputFactory.newInstance();
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            XMLStreamReader reader =
                    factory.createXMLStreamReader(new ByteArrayInputStream(responseBody));
            try {
                while (reader.hasNext()) {
                    if (reader.next() == XMLStreamConstants.START_ELEMENT
                            && reader.getLocalName().equals("acount-list")) {
                        records++;
                        SanctionedEntity entity = toEntity(readRecord(reader));
                        if (entity != null) {
                            entities.add(entity);
                        }
                    }
                }
            } finally {
                reader.close();
            }
        } catch (XMLStreamException | RuntimeException e) {
            throw new ListIngestionException(
                    "Failed to parse SFMS list XML: " + e.getMessage(), ListSource.UA_SFMS, e);
        }
        if (records == 0) {
            throw new ListIngestionException(
                    "SFMS list XML has no acount-list records; the format changed",
                    ListSource.UA_SFMS);
        }
        log.info(
                "SFMS list read [records={}, national={}, unSkipped={}]",
                records,
                entities.size(),
                records - entities.size());
        return entities;
    }

    /** One record: its simple fields and its repeated groups, each group a map of child text. */
    private record Record(
            Map<String, List<String>> fields, Map<String, List<Map<String, String>>> groups) {

        String first(String name) {
            List<String> values = fields.get(name);
            return values == null || values.isEmpty() ? null : values.get(0);
        }

        List<String> all(String name) {
            return fields.getOrDefault(name, List.of());
        }

        List<Map<String, String>> groups(String name) {
            return groups.getOrDefault(name, List.of());
        }
    }

    private static Record readRecord(XMLStreamReader reader) throws XMLStreamException {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        Map<String, List<Map<String, String>>> groups = new LinkedHashMap<>();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.END_ELEMENT
                    && reader.getLocalName().equals("acount-list")) {
                break;
            }
            if (event != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            String name = reader.getLocalName();
            Map<String, String> children = new LinkedHashMap<>();
            StringBuilder text = new StringBuilder();
            int depth = 1;
            String child = null;
            while (depth > 0 && reader.hasNext()) {
                int e = reader.next();
                if (e == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    child = reader.getLocalName();
                } else if (e == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                    child = null;
                } else if (e == XMLStreamConstants.CHARACTERS || e == XMLStreamConstants.CDATA) {
                    if (child != null) {
                        children.merge(child, reader.getText(), String::concat);
                    } else {
                        text.append(reader.getText());
                    }
                }
            }
            if (children.isEmpty()) {
                String value = clean(text.toString());
                if (value != null) {
                    fields.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
                }
            } else {
                Map<String, String> group = new LinkedHashMap<>();
                children.forEach(
                        (k, v) -> {
                            String value = clean(v);
                            if (value != null) {
                                group.put(k, value);
                            }
                        });
                groups.computeIfAbsent(name, k -> new ArrayList<>()).add(group);
            }
        }
        return new Record(fields, groups);
    }

    private static SanctionedEntity toEntity(Record r) {
        String number = r.first("number-entry");
        String program = r.first("program-entry");
        if (number == null || program == null || program.contains(UN_MARK)) {
            return null;
        }
        EntityType type =
                "2".equals(r.first("type-entry")) ? EntityType.INDIVIDUAL : EntityType.ENTITY;

        NameInfo primary = null;
        List<NameInfo> others = new ArrayList<>();
        for (Map<String, String> aka : r.groups("aka-list")) {
            StringJoiner full = new StringJoiner(" ");
            for (String part : List.of("aka-name1", "aka-name2", "aka-name3", "aka-name4")) {
                String value = aka.get(part);
                if (value != null) {
                    full.add(value);
                }
            }
            String name = full.toString();
            if (name.isEmpty()) {
                continue;
            }
            String kind = aka.getOrDefault("type-aka", "");
            if (kind.equals("NE") && primary == null) {
                primary = name(name, NameType.PRIMARY);
            } else {
                NameType nameType =
                        "fka".equalsIgnoreCase(aka.get("category-aka"))
                                ? NameType.FKA
                                : NameType.AKA;
                others.add(name(name, kind.equals("N") ? NameType.PRIMARY : nameType));
            }
        }
        if (primary == null) {
            int listed = indexOfPrimary(others);
            if (listed < 0) {
                return null;
            }
            primary = others.remove(listed);
        }
        List<NameInfo> aliases = new ArrayList<>();
        for (NameInfo other : others) {
            NameInfo alias =
                    other.nameType() == NameType.PRIMARY
                            ? name(other.fullName(), NameType.AKA)
                            : other;
            if (!alias.fullName().equalsIgnoreCase(primary.fullName())
                    && aliases.stream().noneMatch(a -> a.fullName().equals(alias.fullName()))) {
                aliases.add(alias);
            }
        }

        boolean person = type == EntityType.INDIVIDUAL;
        List<LocalDate> births = new ArrayList<>();
        List<String> places = new ArrayList<>();
        StringJoiner remarks = new StringJoiner("\n");
        if (person) {
            for (String birth : r.all("date-of-birth-list")) {
                LocalDate date = compactDate(birth);
                if (date != null) {
                    births.add(date);
                }
            }
            places.addAll(r.all("place-of-birth-list"));
        } else {
            String founded = String.join("; ", r.all("date-of-birth-list"));
            String place = String.join("; ", r.all("place-of-birth-list"));
            if (!founded.isEmpty() || !place.isEmpty()) {
                LocalDate date = compactDate(founded);
                remarks.add(
                        "Founded: "
                                + (date != null ? date.toString() : founded)
                                + (!founded.isEmpty() && !place.isEmpty() ? ", " : "")
                                + place);
            }
        }

        List<Identifier> identifiers = new ArrayList<>();
        for (Map<String, String> doc : r.groups("document-list")) {
            String value = doc.get("document-id");
            if (value == null) {
                continue;
            }
            StringJoiner note = new StringJoiner(", ");
            LocalDate issued = compactDate(doc.get("document-date"));
            if (issued != null) {
                note.add("issued " + issued);
            }
            for (String key : List.of("document-reg", "document-country")) {
                if (doc.get(key) != null) {
                    note.add(doc.get(key));
                }
            }
            String lower = value.toLowerCase(Locale.ROOT);
            IdentifierType idType =
                    lower.contains("паспорт") || lower.contains("passport")
                            ? IdentifierType.PASSPORT
                            : IdentifierType.OTHER;
            identifiers.add(
                    new Identifier(
                            idType, value, null, note.length() == 0 ? null : note.toString()));
        }
        for (String value : r.all("id-number-list")) {
            identifiers.add(
                    new Identifier(
                            person
                                    ? IdentifierType.NATIONAL_ID
                                    : IdentifierType.REGISTRATION_NUMBER,
                            value,
                            null,
                            null));
        }

        List<Address> addresses = new ArrayList<>();
        for (Map<String, String> a : r.groups("address-list")) {
            StringJoiner full = new StringJoiner(", ");
            String line = a.get("address");
            if (line != null) {
                full.add(line);
            }
            for (String key : List.of("city", "state-province", "country")) {
                String value = a.get(key);
                if (value != null && (line == null || !line.contains(value))) {
                    full.add(value);
                }
            }
            if (full.length() > 0) {
                addresses.add(new Address(null, null, null, null, null, full.toString()));
            }
        }

        for (String key : List.of("working-list", "noted-on-conviction", "noted-on-prosecution")) {
            for (String value : r.all(key)) {
                remarks.add(value);
            }
        }
        for (String value : r.all("comments")) {
            remarks.add(value);
        }

        LocalDate entry = compactDate(r.first("date-entry"));
        return new SanctionedEntity(
                "ua-sfms-" + number,
                type,
                ListSource.UA_SFMS,
                primary,
                aliases,
                addresses,
                identifiers,
                r.all("nationality-list"),
                r.all("citizenchip-list"),
                births,
                places,
                remarks.length() == 0 ? null : remarks.toString(),
                List.of(new SanctionsProgram(PROGRAM, program, ListSource.UA_SFMS)),
                entry == null ? null : entry.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                List.of());
    }

    private static int indexOfPrimary(List<NameInfo> names) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).nameType() == NameType.PRIMARY) {
                return i;
            }
        }
        return names.isEmpty() ? -1 : 0;
    }

    private static NameInfo name(String full, NameType type) {
        return new NameInfo(
                full,
                null,
                null,
                null,
                null,
                type,
                full.contains(" ") ? NameStrength.STRONG : NameStrength.WEAK,
                script(full));
    }

    /** The script of a name, from its first letter outside the Latin alphabet. */
    static ScriptType script(String value) {
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            Character.UnicodeScript s = Character.UnicodeScript.of(cp);
            if (s == Character.UnicodeScript.CYRILLIC) {
                return ScriptType.CYRILLIC;
            }
            if (s == Character.UnicodeScript.ARABIC) {
                return ScriptType.ARABIC;
            }
            i += Character.charCount(cp);
        }
        return ScriptType.LATIN;
    }

    /** Reads a date written {@code yyyyMMdd}; anything else (a year, a month name) gives null. */
    static LocalDate compactDate(String value) {
        if (value == null || !value.strip().matches("\\d{8}")) {
            return null;
        }
        String v = value.strip();
        try {
            return LocalDate.of(
                    Integer.parseInt(v.substring(0, 4)),
                    Integer.parseInt(v.substring(4, 6)),
                    Integer.parseInt(v.substring(6, 8)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String v = value.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return v.isEmpty() ? null : v;
    }
}
