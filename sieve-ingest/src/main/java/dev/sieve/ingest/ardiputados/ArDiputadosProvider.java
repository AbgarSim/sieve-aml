package dev.sieve.ingest.ardiputados;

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
import dev.sieve.ingest.HtmlTables;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the sitting members of Argentina's Chamber of Deputies from the Chamber's current roll
 * ("Nómina Actual"), as politically exposed persons.
 *
 * <p>The page {@code hcdn.gob.ar/diputados/} carries one table, {@code tablaDiputados}, with the
 * 257 deputies: name (family name, comma, given names, sometimes a nickname in quotes), district,
 * bloc, mandate, start and end of the mandate and date of birth. Photos are not read. Ids are
 * {@code ar-dip-} plus the deputy's page slug. Tagged {@link RiskTopic#PEP}, so the public site
 * does not publish these records.
 *
 * @see <a href="https://www.hcdn.gob.ar/diputados/">Honorable Cámara de Diputados de la Nación</a>
 */
public final class ArDiputadosProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://www.hcdn.gob.ar/diputados/";
    private static final Pattern TABLE =
            Pattern.compile(
                    "<table[^>]*id=\"tablaDiputados\".*?</table>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern HREF =
            Pattern.compile("href=\"([^\"/]+)/?\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern NICKNAME = Pattern.compile("[\"“”]([^\"“”]+)[\"“”]");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Creates a provider that reads the Chamber's current roll. */
    public ArDiputadosProvider() {
        super(ListSource.AR_DIPUTADOS, URI.create(DEFAULT_URL), "text/html");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the roll URL
     * @param httpClient the HTTP client to use
     */
    public ArDiputadosProvider(URI uri, HttpClient httpClient) {
        super(ListSource.AR_DIPUTADOS, uri, "text/html", httpClient, Duration.ofSeconds(60));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    /**
     * Builds the entities from the roll page.
     *
     * @param html the page
     * @return one entity per deputy
     * @throws ListIngestionException if the page holds no deputies table or no deputy
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        Matcher table = TABLE.matcher(html);
        if (!table.find()) {
            throw new ListIngestionException(
                    "Chamber of Deputies page had no deputies table; the page changed",
                    ListSource.AR_DIPUTADOS);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<SanctionedEntity> entities = new ArrayList<>();
        for (List<String> row : HtmlTables.tables(table.group()).get(0)) {
            if (row.size() < 8) {
                continue;
            }
            Matcher href = HREF.matcher(row.get(1));
            String displayed = HtmlTables.text(row.get(1));
            int comma = displayed.indexOf(',');
            if (!href.find() || comma <= 0 || !seen.add(href.group(1))) {
                continue;
            }
            String family = displayed.substring(0, comma).strip();
            String rest = displayed.substring(comma + 1).strip();
            Matcher nick = NICKNAME.matcher(rest);
            String nickname = null;
            if (nick.find()) {
                nickname = nick.group(1).strip();
                rest = nick.replaceAll(" ").replaceAll("\\s+", " ").strip();
            }
            String given = rest.isEmpty() ? null : rest;
            String full = given == null ? family : given + " " + family;
            List<NameInfo> aliases = new ArrayList<>();
            if (nickname != null && !nickname.isEmpty()) {
                aliases.add(
                        new NameInfo(
                                nickname + " " + family,
                                nickname,
                                family,
                                null,
                                null,
                                NameType.AKA,
                                NameStrength.WEAK,
                                ScriptType.LATIN));
            }
            StringBuilder role = new StringBuilder("Deputy of Argentina");
            String district = blankToNull(HtmlTables.text(row.get(2)));
            if (district != null) {
                role.append(" for ").append(district);
            }
            String bloc = blankToNull(HtmlTables.text(row.get(3)));
            if (bloc != null) {
                role.append("; bloc: ").append(bloc);
            }
            LocalDate from = date(HtmlTables.text(row.get(5)));
            LocalDate to = date(HtmlTables.text(row.get(6)));
            if (from != null && to != null) {
                role.append("; term ").append(from).append(" to ").append(to);
            }
            LocalDate born = date(HtmlTables.text(row.get(7)));
            entities.add(
                    new SanctionedEntity(
                            "ar-dip-" + href.group(1),
                            EntityType.INDIVIDUAL,
                            ListSource.AR_DIPUTADOS,
                            new NameInfo(
                                    full,
                                    given,
                                    family,
                                    null,
                                    null,
                                    NameType.PRIMARY,
                                    NameStrength.STRONG,
                                    ScriptType.LATIN),
                            aliases,
                            List.of(),
                            List.of(),
                            List.of("AR"),
                            List.of(),
                            born == null ? List.of() : List.of(born),
                            List.of(),
                            role.toString(),
                            List.of(
                                    new SanctionsProgram(
                                            "AR-DIPUTADOS",
                                            "Deputy of Argentina",
                                            ListSource.AR_DIPUTADOS)),
                            null,
                            Instant.now(),
                            Set.of(RiskTopic.PEP),
                            List.of()));
        }
        if (entities.isEmpty()) {
            throw new ListIngestionException(
                    "Chamber of Deputies page had no deputies; the page changed",
                    ListSource.AR_DIPUTADOS);
        }
        return entities;
    }

    private static LocalDate date(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(s.strip(), DAY);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
