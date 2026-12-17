package dev.sieve.ingest.ukpsc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.BufferedReader;
import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the UK register of people with significant control (PSC) line by line and finds the UK
 * companies that a listed party controls, directly or through other UK companies.
 *
 * <p>A register entry is matched to a listed party in one of three ways:
 *
 * <ul>
 *   <li>a <b>person</b> by name and date of birth: the given, middle and family names in the
 *       register, in any order, equal a name of a listed person (all of it, or given and family
 *       name alone), and the register's month and year of birth equal a date of birth the list
 *       states. A name of two words must also come with a nationality the list states, as two-word
 *       names are shared by many people. When the list states only a year of birth, the name must
 *       have three words or more and the nationality must agree. A listed person with no date of
 *       birth is never matched;
 *   <li>a <b>company</b> by UK company number: the register states the owner's registration number,
 *       and a list states the same number for a party as a UK company number;
 *   <li>a <b>company</b> by name and country: the owner's name equals a listed company's name,
 *       letters and digits only, with "Ltd" read as "Limited", and the owner is registered in a
 *       country the list gives for the company (its address or nationality).
 * </ul>
 *
 * <p>Only entries that give control count (see {@link PscControl#majority()}), and entries the
 * register marks ceased are skipped. Every controlling entry whose owner is itself a UK company is
 * kept as well, so that companies further down a chain can be followed from a company found.
 */
final class PscLinkFinder {

    /** How many company levels below a listed party are followed. */
    static final int MAX_DEPTH = 6;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern NOT_LETTER = Pattern.compile("[^\\p{L}]+");
    private static final Pattern NOT_LETTER_OR_DIGIT = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern UK_NUMBER =
            Pattern.compile(
                    "(?<![A-Z0-9])((?:SC|NI|OC|SO|NC|NL|R0|LP|SL|FC|SF|NF|GE|ZC|IP|SP|RS|RC|SR|"
                            + "IC|SI|NP|NO|NR|OE)?\\d{5,8})(?![A-Z0-9])");
    private static final Pattern UK_CONTEXT =
            Pattern.compile(
                    "\\b(UK|U\\.K\\.|GB|United Kingdom|England|Wales|Scotland|Northern Ireland|"
                            + "Companies House|Great Britain)\\b",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_UK =
            Pattern.compile(
                    "New South Wales|Virgin Islands|UK Overseas Territor",
                    Pattern.CASE_INSENSITIVE);

    /** A listed party, as the finder matched it. */
    record Party(SanctionedEntity entity, String matchedBy) {}

    /**
     * One controlling entry: who controls {@code company} and how.
     *
     * @param company the controlled company's number
     * @param party the listed party, or {@code null} when the owner is a company found on the way
     * @param ownerCompany the owner's UK company number, or {@code null} when it states none
     * @param ownerName the owner's name as the register writes it
     * @param control the natures of control
     * @param notifiedOn when the company notified the register, or {@code null}
     */
    record Link(
            String company,
            Party party,
            String ownerCompany,
            String ownerName,
            PscControl control,
            LocalDate notifiedOn) {}

    private final Map<String, List<Listed>> people = new HashMap<>();
    private final Map<String, SanctionedEntity> companyNames = new HashMap<>();
    private final Map<String, SanctionedEntity> companyNumbers = new LinkedHashMap<>();
    private final Map<String, List<Link>> direct = new LinkedHashMap<>();
    private final Map<String, List<Link>> byOwnerCompany = new HashMap<>();
    private final Map<String, List<PscOwner>> owners = new LinkedHashMap<>();
    private long lines;
    private long controlling;

    private record Listed(SanctionedEntity entity, List<LocalDate> datesOfBirth) {}

    /**
     * Indexes the listed parties whose control of UK companies is looked for.
     *
     * @param listed the parties of the sanctions lists followed
     */
    PscLinkFinder(List<SanctionedEntity> listed) {
        for (SanctionedEntity entity : listed) {
            if (entity.entityType() == EntityType.INDIVIDUAL) {
                if (entity.datesOfBirth().isEmpty()) {
                    continue;
                }
                Listed person = new Listed(entity, entity.datesOfBirth());
                for (String key : personKeys(entity)) {
                    people.computeIfAbsent(key, k -> new ArrayList<>(1)).add(person);
                }
            } else if (legalEntity(entity.entityType())) {
                companyKey(entity.primaryName())
                        .ifPresent(k -> companyNames.putIfAbsent(k, entity));
                for (NameInfo alias : entity.aliases()) {
                    companyKey(alias).ifPresent(k -> companyNames.putIfAbsent(k, entity));
                }
                for (Identifier identifier : entity.identifiers()) {
                    String number = ukCompanyNumber(identifier);
                    if (number != null) {
                        companyNumbers.putIfAbsent(number, entity);
                    }
                }
            }
        }
    }

    /** The UK company numbers that lists state for their parties, with the party. */
    Map<String, SanctionedEntity> listedCompanyNumbers() {
        return companyNumbers;
    }

    /** Whether a listed party of this kind can own companies: people, ships and planes cannot. */
    static boolean legalEntity(EntityType type) {
        return type == EntityType.ENTITY
                || type == EntityType.COMPANY
                || type == EntityType.ORGANIZATION;
    }

    /**
     * Reads the whole register, one JSON record per line.
     *
     * @param reader the register's lines
     * @throws IOException if reading fails
     */
    void readAll(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            accept(line);
        }
    }

    /**
     * Reads one register line. Lines that are not controlling entries are ignored.
     *
     * @param line one JSON record of the register
     * @throws IOException if the line is not JSON
     */
    void accept(String line) throws IOException {
        lines++;
        String lineCompany = companyNumberOf(line);
        if (lineCompany != null
                && companyNumbers.containsKey(lineCompany)
                && !line.contains("\"ceased_on\"")) {
            owner(lineCompany, MAPPER.readTree(line).path("data"));
        }
        if (line.isBlank()
                || line.contains("\"ceased_on\"")
                || !(line.contains("-to-75-")
                        || line.contains("-to-100-")
                        || line.contains("right-to-appoint-and-remove-"))) {
            return;
        }
        JsonNode record = MAPPER.readTree(line);
        String company = text(record.get("company_number"));
        JsonNode data = record.get("data");
        if (company == null || data == null || data.path("ceased").asBoolean(false)) {
            return;
        }
        List<String> natures = new ArrayList<>();
        data.path("natures_of_control").forEach(n -> natures.add(n.asText().intern()));
        PscControl control = new PscControl(natures);
        if (!control.majority()) {
            return;
        }
        controlling++;
        String kind = data.path("kind").asText("");
        String name = text(data.get("name"));
        LocalDate notified = date(text(data.get("notified_on")));
        company = company.toUpperCase(Locale.ROOT);
        if (kind.startsWith("individual-")) {
            Party party = matchPerson(data);
            if (party != null) {
                add(direct, company, new Link(company, party, null, name, control, notified));
            }
        } else if (kind.startsWith("corporate-entity-") || kind.startsWith("legal-person-")) {
            JsonNode id = data.path("identification");
            String number = ukRegistration(id);
            Party party = matchCompany(name, id);
            Link link = new Link(company, party, number, name, control, notified);
            if (party != null) {
                add(direct, company, link);
            }
            if (number != null) {
                add(byOwnerCompany, number, link);
            }
        }
    }

    /**
     * The current owners the register names for each listed UK company, by company number. Every
     * entry counts, whatever share it states; statements without an owner and ceased entries do
     * not.
     *
     * @return the owners by company number, in the order read
     */
    Map<String, List<PscOwner>> owners() {
        return owners;
    }

    private void owner(String company, JsonNode data) {
        if (data.path("ceased").asBoolean(false)) {
            return;
        }
        String kind = data.path("kind").asText("");
        String type;
        if (kind.startsWith("individual-")) {
            type = "person";
        } else if (kind.startsWith("corporate-entity-")) {
            type = "company";
        } else if (kind.startsWith("legal-person-")) {
            type = "legal-person";
        } else if (kind.startsWith("super-secure-")) {
            type = "protected";
        } else {
            return; // a statement that no owner is known, or an exemption
        }
        String self = text(data.path("links").get("self"));
        String id =
                "psc-"
                        + (self == null
                                ? company
                                        + "-"
                                        + (owners.getOrDefault(company, List.of()).size() + 1)
                                : self.substring(self.lastIndexOf('/') + 1));
        List<String> natures = new ArrayList<>();
        data.path("natures_of_control").forEach(n -> natures.add(n.asText()));
        PscControl control = new PscControl(natures);
        String name = null;
        String country = null;
        String listed = null;
        if (type.equals("person")) {
            JsonNode elements = data.path("name_elements");
            List<String> parts = new ArrayList<>();
            for (String field : List.of("forename", "middle_name", "surname")) {
                String part = text(elements.get(field));
                if (part != null) {
                    parts.add(part);
                }
            }
            name = parts.isEmpty() ? text(data.get("name")) : String.join(" ", parts);
            country = text(data.get("country_of_residence"));
            Party party = matchPerson(data);
            listed = party == null ? null : key(party.entity());
        } else if (!type.equals("protected")) {
            name = text(data.get("name"));
            JsonNode identification = data.path("identification");
            country = text(identification.get("country_registered"));
            if (country == null) {
                country = text(identification.get("legal_authority"));
            }
            Party party = matchCompany(name, identification);
            listed = party == null ? null : key(party.entity());
        }
        add(
                owners,
                company,
                new PscOwner(
                        id,
                        type,
                        name,
                        country,
                        type.equals("protected")
                                ? "details withheld by Companies House"
                                : control.describe(),
                        control.share(),
                        date(text(data.get("notified_on"))),
                        listed));
    }

    private static String key(SanctionedEntity entity) {
        return entity.listSource().name() + "/" + entity.id();
    }

    /** The company number at the start of a register line, without parsing the JSON. */
    static String companyNumberOf(String line) {
        String marker = "\"company_number\":\"";
        int start = line.indexOf(marker);
        if (start < 0 || start > 4) {
            return null;
        }
        start += marker.length();
        int end = line.indexOf('"', start);
        return end < 0 ? null : line.substring(start, end).toUpperCase(Locale.ROOT);
    }

    /** How many lines were read. */
    long lines() {
        return lines;
    }

    /** How many lines were controlling entries. */
    long controlling() {
        return controlling;
    }

    /**
     * The companies a listed party controls, directly or through other companies found, with every
     * link that leads to each from a listed party or a company found. The companies with a UK
     * company number on a list are starting points too, as the parties' own companies.
     *
     * @return the controlled companies by number, in the order found
     */
    Map<String, List<Link>> controlled() {
        Map<String, List<Link>> found = new LinkedHashMap<>();
        Set<String> frontier = new LinkedHashSet<>();
        for (Map.Entry<String, List<Link>> entry : direct.entrySet()) {
            if (companyNumbers.containsKey(entry.getKey())) {
                continue; // listed itself
            }
            found.put(entry.getKey(), new ArrayList<>(entry.getValue()));
            frontier.add(entry.getKey());
        }
        // a listed UK company's own subsidiaries
        for (Map.Entry<String, SanctionedEntity> listed : companyNumbers.entrySet()) {
            for (Link link : byOwnerCompany.getOrDefault(listed.getKey(), List.of())) {
                if (companyNumbers.containsKey(link.company())) {
                    continue;
                }
                Link owned =
                        new Link(
                                link.company(),
                                new Party(
                                        listed.getValue(), "UK company number " + listed.getKey()),
                                link.ownerCompany(),
                                link.ownerName(),
                                link.control(),
                                link.notifiedOn());
                List<Link> links = found.computeIfAbsent(link.company(), k -> new ArrayList<>());
                if (links.stream().noneMatch(l -> sameOwner(l, owned))) {
                    links.add(owned);
                }
                frontier.add(link.company());
            }
        }
        for (int depth = 2; depth <= MAX_DEPTH && !frontier.isEmpty(); depth++) {
            Set<String> next = new LinkedHashSet<>();
            for (String owner : frontier) {
                for (Link link : byOwnerCompany.getOrDefault(owner, List.of())) {
                    if (companyNumbers.containsKey(link.company())
                            || link.company().equals(owner)) {
                        continue;
                    }
                    List<Link> links = found.get(link.company());
                    if (links == null) {
                        links = new ArrayList<>();
                        found.put(link.company(), links);
                        next.add(link.company());
                    }
                    if (links.stream().noneMatch(l -> sameOwner(l, link))) {
                        links.add(link);
                    }
                }
            }
            frontier = next;
        }
        return found;
    }

    private static boolean sameOwner(Link a, Link b) {
        if (a.party() != null && b.party() != null) {
            return a.party().entity().id().equals(b.party().entity().id());
        }
        return a.party() == null
                && b.party() == null
                && Objects.equals(a.ownerCompany(), b.ownerCompany());
    }

    private Party matchCompany(String name, JsonNode identification) {
        String number = ukRegistration(identification);
        if (number != null && companyNumbers.containsKey(number)) {
            return new Party(companyNumbers.get(number), "UK company number " + number);
        }
        if (name == null) {
            return null;
        }
        SanctionedEntity byName = companyNames.get(companyKey(name));
        Set<String> registered = countries(identification.path("country_registered").asText(null));
        if (registered.isEmpty()) {
            registered = countries(identification.path("legal_authority").asText(null));
        }
        // a name alone is shared by unrelated companies in other countries
        if (byName != null && sameCountry(registered, listedCountries(byName, true))) {
            return new Party(byName, "name");
        }
        return null;
    }

    private Party matchPerson(JsonNode data) {
        JsonNode birth = data.path("date_of_birth");
        int year = birth.path("year").asInt(0);
        int month = birth.path("month").asInt(0);
        if (year == 0) {
            return null;
        }
        JsonNode elements = data.path("name_elements");
        List<String> given = tokens(text(elements.get("forename")));
        List<String> middle = tokens(text(elements.get("middle_name")));
        List<String> family = tokens(text(elements.get("surname")));
        if (given.isEmpty() || family.isEmpty()) {
            return null;
        }
        List<String> all = new ArrayList<>(given);
        all.addAll(middle);
        all.addAll(family);
        List<String> keys = new ArrayList<>(2);
        keys.add(key(all));
        if (!middle.isEmpty()) {
            List<String> short_ = new ArrayList<>(given);
            short_.addAll(family);
            keys.add(key(short_));
        }
        Set<String> nationality = countries(text(data.get("nationality")));
        for (String key : keys) {
            int words = key.split(" ").length;
            for (Listed person : people.getOrDefault(key, List.of())) {
                boolean sameNationality =
                        sameCountry(nationality, listedCountries(person.entity(), false));
                for (LocalDate born : person.datesOfBirth()) {
                    if (born.getYear() != year) {
                        continue;
                    }
                    // the lists write a year of birth alone as 1 January
                    boolean monthKnown = !(born.getMonthValue() == 1 && born.getDayOfMonth() == 1);
                    boolean sameMonth = monthKnown && month == born.getMonthValue();
                    if (sameMonth && (words >= 3 || sameNationality)) {
                        return new Party(person.entity(), "name and date of birth");
                    }
                    if (!monthKnown && words >= 3 && sameNationality) {
                        return new Party(person.entity(), "name, year of birth and nationality");
                    }
                }
            }
        }
        return null;
    }

    /**
     * The countries a listed party is tied to: its nationalities and citizenships, and for a
     * company also the countries of its addresses.
     */
    static Set<String> listedCountries(SanctionedEntity entity, boolean addresses) {
        Set<String> countries = new LinkedHashSet<>();
        for (String value : entity.nationalities()) {
            countries.addAll(countries(value));
        }
        for (String value : entity.citizenships()) {
            countries.addAll(countries(value));
        }
        if (addresses) {
            for (dev.sieve.core.model.Address address : entity.addresses()) {
                countries.addAll(countries(address.country()));
            }
        }
        return countries;
    }

    /** Whether two sets of country keys share one; never when either is empty. */
    static boolean sameCountry(Set<String> a, Set<String> b) {
        for (String country : a) {
            if (b.contains(country)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rough country keys for country names and nationality words, so that "Russian" and "Russian
     * Federation", or "Cypriot" and "Cyprus", agree: the first four letters of the name, with the
     * parts of the UK, the US, the Emirates and a few irregular words mapped by hand.
     *
     * @param text one or more countries or nationalities, separated by commas or slashes
     * @return the keys, empty when the text names none
     */
    static Set<String> countries(String text) {
        Set<String> keys = new LinkedHashSet<>();
        if (text == null) {
            return keys;
        }
        for (String part : text.split("[,/;]| and ")) {
            List<String> words = tokens(part);
            if (words.isEmpty()) {
                continue;
            }
            String joined = String.join(" ", words);
            String key =
                    switch (joined) {
                        case "uk",
                                        "gb",
                                        "gbr",
                                        "united kingdom",
                                        "great britain",
                                        "britain",
                                        "british",
                                        "england",
                                        "wales",
                                        "scotland",
                                        "northern ireland",
                                        "english",
                                        "welsh",
                                        "scottish",
                                        "england wales",
                                        "citizen uk" ->
                                "uk";
                        case "us", "usa", "united states", "united states of america", "american" ->
                                "us";
                        case "uae", "united arab emirates", "emirati" -> "ae";
                        case "dutch", "netherlands", "the netherlands" -> "nl";
                        case "swiss", "switzerland" -> "ch";
                        case "french", "france" -> "fr";
                        case "turkish", "turkey", "turkiye" -> "tr";
                        default -> null;
                    };
            if (key == null) {
                String first = words.get(0);
                boolean twoWords =
                        words.size() > 1
                                && Set.of(
                                                "south", "north", "new", "sri", "el", "costa",
                                                "saint", "hong", "sierra", "san", "papua",
                                                "burkina", "united", "czech", "the")
                                        .contains(first);
                key = twoWords ? first + " " + stem(words.get(1)) : stem(first);
            }
            keys.add(key);
        }
        return keys;
    }

    private static String stem(String word) {
        return word.length() <= 4 ? word : word.substring(0, 4);
    }

    /** Name keys of a listed person: every name in full, and given plus family name alone. */
    static Set<String> personKeys(SanctionedEntity entity) {
        Set<String> keys = new LinkedHashSet<>();
        List<NameInfo> names = new ArrayList<>();
        names.add(entity.primaryName());
        names.addAll(entity.aliases());
        for (NameInfo name : names) {
            if (name == null) {
                continue;
            }
            List<String> full = tokens(name.fullName());
            if (full.size() >= 2) {
                keys.add(key(full));
            }
            List<String> given = tokens(name.givenName());
            List<String> family = tokens(name.familyName());
            if (!given.isEmpty() && !family.isEmpty()) {
                List<String> both = new ArrayList<>(given);
                both.addAll(family);
                keys.add(key(both));
            }
        }
        return keys;
    }

    /** Lower-case words of letters only, marks taken off. */
    static List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String plain =
                MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                        .replaceAll("")
                        .toLowerCase(Locale.ROOT);
        return Arrays.stream(NOT_LETTER.split(plain)).filter(t -> !t.isEmpty()).toList();
    }

    private static String key(List<String> tokens) {
        return String.join(" ", tokens.stream().sorted().toList());
    }

    private static java.util.Optional<String> companyKey(NameInfo name) {
        String key = name == null ? "" : companyKey(name.fullName());
        return key.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(key);
    }

    /** A company name as letters and digits only, lower case, with "ltd" read as "limited". */
    static String companyKey(String name) {
        if (name == null) {
            return "";
        }
        String plain =
                MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD))
                        .replaceAll("")
                        .toLowerCase(Locale.ROOT);
        StringBuilder key = new StringBuilder();
        for (String token : NOT_LETTER_OR_DIGIT.split(plain)) {
            key.append(token.equals("ltd") ? "limited" : token);
        }
        return key.toString();
    }

    /**
     * The UK company number a list states in an identifier, such as "UK Company no. 06527449", or
     * {@code null} when the identifier is not one. The identifier must say that it is a UK number,
     * in its value, its remarks or its issuing country, as many countries use 8-digit numbers.
     */
    static String ukCompanyNumber(Identifier identifier) {
        if (identifier == null || identifier.value() == null) {
            return null;
        }
        String context =
                identifier.value()
                        + " "
                        + Objects.requireNonNullElse(identifier.remarks(), "")
                        + " "
                        + Objects.requireNonNullElse(identifier.issuingCountry(), "");
        if (!uk(context)) {
            return null;
        }
        Matcher m = UK_NUMBER.matcher(identifier.value().toUpperCase(Locale.ROOT));
        return m.find() ? pad(m.group(1)) : null;
    }

    /** The owner's UK company number when the register says it is registered in the UK. */
    static String ukRegistration(JsonNode identification) {
        String number = text(identification.get("registration_number"));
        if (number == null) {
            return null;
        }
        String where =
                identification.path("country_registered").asText("")
                        + " "
                        + identification.path("place_registered").asText("")
                        + " "
                        + identification.path("legal_authority").asText("");
        if (!uk(where)) {
            return null;
        }
        String compact = number.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        Matcher m = UK_NUMBER.matcher(compact);
        return m.matches() ? pad(m.group(1)) : null;
    }

    private static boolean uk(String text) {
        return UK_CONTEXT.matcher(NOT_UK.matcher(text).replaceAll(" ")).find();
    }

    /** Pads a company number to the register's eight characters: "6527449" is "06527449". */
    static String pad(String number) {
        int letters = 0;
        while (letters < number.length() && Character.isLetter(number.charAt(letters))) {
            letters++;
        }
        String prefix = number.substring(0, letters);
        String digits = number.substring(letters);
        int width = 8 - prefix.length();
        return digits.length() >= width
                ? number
                : prefix + "0".repeat(width - digits.length()) + digits;
    }

    private static <T> void add(Map<String, List<T>> map, String key, T value) {
        map.computeIfAbsent(key, k -> new ArrayList<>(1)).add(value);
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText().strip();
        return text.isEmpty() ? null : text;
    }

    private static LocalDate date(String text) {
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
