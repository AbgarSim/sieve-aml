package dev.sieve.ingest.czpsp;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.Charset;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches the members of the current Chamber of Deputies of the Czech Republic (Poslanecká
 * sněmovna) from the Chamber's open data archive, as politically exposed persons.
 *
 * <p>The archive {@code poslanci.zip} holds pipe-separated tables in Windows-1250: {@code
 * osoby.unl} (persons: titles, family and given name, date of birth, sex), {@code organy.unl}
 * (bodies: each term of the Chamber, each parliamentary club) and {@code zarazeni.unl} (memberships
 * with start and end). The provider takes the latest term of the Chamber, keeps every person with a
 * membership in it (members who left during the term too, with the end date) and names the
 * parliamentary club they currently belong to. Ids are {@code cz-mp-} plus the person id. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://www.psp.cz/sqw/hp.sqw?k=1300">Poslanecká sněmovna open data</a>
 */
public final class CzChamberOfDeputiesProvider extends AbstractListProvider {

    private static final String DEFAULT_URL =
            "https://www.psp.cz/eknih/cdrom/opendata/poslanci.zip";
    private static final Charset CP1250 = Charset.forName("windows-1250");
    private static final Set<String> FILES = Set.of("osoby.unl", "organy.unl", "zarazeni.unl");
    private static final String CHAMBER_TYPE = "11";
    private static final String CLUB_TYPE = "1";
    private static final String MEMBERSHIP = "0";

    /** Creates a provider that reads the Chamber's open data archive. */
    public CzChamberOfDeputiesProvider() {
        super(ListSource.CZ_CHAMBER_OF_DEPUTIES, URI.create(DEFAULT_URL), "application/zip");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the archive
     * @param httpClient the HTTP client to use
     */
    public CzChamberOfDeputiesProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.CZ_CHAMBER_OF_DEPUTIES,
                uri,
                "application/zip",
                httpClient,
                Duration.ofSeconds(90));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        Map<String, String> tables = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(body))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (FILES.contains(e.getName())) {
                    tables.put(e.getName(), new String(zip.readAllBytes(), CP1250));
                }
            }
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to read the Chamber of Deputies archive: " + e.getMessage(),
                    ListSource.CZ_CHAMBER_OF_DEPUTIES,
                    e);
        }
        if (!tables.keySet().containsAll(FILES)) {
            throw new ListIngestionException(
                    "Chamber of Deputies archive misses tables, has " + tables.keySet(),
                    ListSource.CZ_CHAMBER_OF_DEPUTIES);
        }
        return parse(tables.get("osoby.unl"), tables.get("organy.unl"), tables.get("zarazeni.unl"));
    }

    /**
     * Builds the entities from the three tables.
     *
     * @param persons {@code osoby.unl}
     * @param bodies {@code organy.unl}
     * @param memberships {@code zarazeni.unl}
     * @return one entity per member of the latest term
     */
    static List<SanctionedEntity> parse(String persons, String bodies, String memberships) {
        String term = null;
        LocalDate termStart = null;
        String termLabel = null;
        Map<String, String[]> organs = new HashMap<>();
        for (String[] o : rows(bodies)) {
            if (o.length < 8) {
                continue;
            }
            organs.put(o[0], o);
            if (CHAMBER_TYPE.equals(o[2]) && o[3].startsWith("PSP")) {
                LocalDate from = czDate(o[6]);
                if (from != null && (termStart == null || from.isAfter(termStart))) {
                    term = o[0];
                    termStart = from;
                    termLabel = o[3];
                }
            }
        }
        if (term == null) {
            throw new ListIngestionException(
                    "Chamber of Deputies archive names no term of the Chamber",
                    ListSource.CZ_CHAMBER_OF_DEPUTIES);
        }
        Map<String, LocalDate[]> seat = new LinkedHashMap<>();
        Map<String, String> club = new HashMap<>();
        for (String[] z : rows(memberships)) {
            if (z.length < 5 || !MEMBERSHIP.equals(z[2])) {
                continue;
            }
            LocalDate from = isoDate(z[3]);
            LocalDate to = isoDate(z[4]);
            if (term.equals(z[1])) {
                seat.put(z[0], new LocalDate[] {from, to});
                continue;
            }
            String[] o = organs.get(z[1]);
            if (o != null && CLUB_TYPE.equals(o[2]) && term.equals(o[1]) && to == null) {
                club.put(z[0], o[5].isBlank() ? o[4] : o[5]);
            }
        }
        Map<String, String[]> people = new HashMap<>();
        for (String[] p : rows(persons)) {
            if (p.length >= 7) {
                people.put(p[0], p);
            }
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, LocalDate[]> s : seat.entrySet()) {
            String[] p = people.get(s.getKey());
            if (p == null || p[2].isBlank() || p[3].isBlank()) {
                continue;
            }
            if (p.length > 8 && !p[8].isBlank()) {
                continue;
            }
            String family = p[2].strip();
            String given = p[3].strip();
            String before = p[1].strip();
            String after = p[4].strip();
            List<NameInfo> aliases = new ArrayList<>();
            if (!before.isEmpty() || !after.isEmpty()) {
                String titled =
                        ((before.isEmpty() ? "" : before + " ")
                                        + given
                                        + " "
                                        + family
                                        + (after.isEmpty() ? "" : ", " + after))
                                .strip();
                aliases.add(name(titled, given, family, NameType.AKA));
            }
            LocalDate born = czDate(p[5]);
            LocalDate from = s.getValue()[0];
            LocalDate to = s.getValue()[1];
            StringBuilder role =
                    new StringBuilder("Member of the Chamber of Deputies of the Czech Republic (")
                            .append(termLabel)
                            .append(')');
            String clubName = club.get(s.getKey());
            if (clubName != null) {
                role.append("; ").append(clubName);
            }
            if (from != null) {
                role.append("; since ").append(from);
            }
            if (to != null) {
                role.append("; until ").append(to);
            }
            SanctionedEntity entity =
                    new SanctionedEntity(
                            "cz-mp-" + s.getKey(),
                            EntityType.INDIVIDUAL,
                            ListSource.CZ_CHAMBER_OF_DEPUTIES,
                            name(given + " " + family, given, family, NameType.PRIMARY),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("CZ"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "CZ-CHAMBER-OF-DEPUTIES",
                                            "Member of the Chamber of Deputies of the Czech"
                                                    + " Republic",
                                            ListSource.CZ_CHAMBER_OF_DEPUTIES)),
                            from == null ? null : from.atStartOfDay(ZoneOffset.UTC).toInstant(),
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of());
            String sex = p[6].strip();
            entities.add(
                    "M".equals(sex)
                            ? entity.withGender(Gender.MALE)
                            : "Z".equals(sex) || "Ž".equals(sex)
                                    ? entity.withGender(Gender.FEMALE)
                                    : entity);
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber of Deputies archive lists no members of term " + termLabel,
                    ListSource.CZ_CHAMBER_OF_DEPUTIES);
        }
        return entities;
    }

    private static List<String[]> rows(String table) {
        List<String[]> out = new ArrayList<>();
        for (String line : table.split("\r?\n")) {
            if (!line.isBlank()) {
                out.add(line.split("\\|", -1));
            }
        }
        return out;
    }

    private static NameInfo name(String full, String given, String family, NameType type) {
        return new NameInfo(
                full, given, family, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    /** Reads {@code dd.mm.yyyy}. */
    private static LocalDate czDate(String s) {
        String v = s == null ? "" : s.strip();
        if (!v.matches("\\d{2}\\.\\d{2}\\.\\d{4}")) {
            return null;
        }
        try {
            return LocalDate.of(
                    Integer.parseInt(v.substring(6)),
                    Integer.parseInt(v.substring(3, 5)),
                    Integer.parseInt(v.substring(0, 2)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Reads {@code yyyy-mm-dd hh}. */
    private static LocalDate isoDate(String s) {
        String v = s == null ? "" : s.strip();
        if (v.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(v.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
