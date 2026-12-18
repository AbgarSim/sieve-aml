package dev.sieve.ingest.tr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import dev.sieve.ingest.StableIds;
import java.io.IOException;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches the trading bans of Turkey's Capital Markets Board (SPK): people and companies banned
 * from trading on Borsa Istanbul and other organised markets after market-abuse investigations.
 *
 * <p>The board's administrative sanctions site is a single-page app whose "show all records" button
 * calls {@code /api/IslemYasagi}, which answers every ban as JSON: the name (with a running count
 * in brackets, such as {@code (3)}), the share and its code, the board decision number and date,
 * and the decision text. The provider drops the bracketed count and groups bans by name, one entity
 * per person or company with each ban in its remarks. The decision text states the ban's length ("2
 * yıl", "6 ay süreyle"); bans whose length has run out are left out, and bans without a stated
 * length are kept. Names with company words are typed as organisations. Ids are {@code tr-spk-}
 * plus a hash of the name. Tagged {@link RiskTopic#REGULATORY}.
 *
 * @see <a href="https://idariyaptirimlar.spk.gov.tr/IslemYasaklari">SPK: trading bans</a>
 */
public final class TrSpkTradingBansProvider extends AbstractListProvider {

    private static final String DEFAULT_URL = "https://idariyaptirimlar.spk.gov.tr/api/IslemYasagi";
    private static final String PROGRAM = "TR-SPK-BAN";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Locale TR = Locale.forLanguageTag("tr");

    private static final Pattern COUNT = Pattern.compile("\\s*\\(\\d+\\)\\s*$");
    private static final Pattern LENGTH =
            Pattern.compile(
                    "(\\d+)\\s*(ay|yıl)\\s*(?:süreyle\\s*)?(?:geçici\\s*)?işlem",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern COMPANY =
            Pattern.compile(
                    "(?iu)\\b(?:A\\.?Ş\\.?|ANONİM|ŞİRKETİ|LİMİTED|LTD|HOLDİNG|KOLLEKTİF|"
                            + "KOOPERATİF|SANAYİ|TİCARET|YATIRIM|FONU)\\b");

    /** One trading ban as the board publishes it. */
    record Ban(
            String name,
            String share,
            String shareCode,
            String decisionNo,
            LocalDate decisionDate,
            LocalDate ends) {}

    /** Creates a provider that reads the board's sanctions API. */
    public TrSpkTradingBansProvider() {
        super(ListSource.TR_SPK_TRADING_BANS, URI.create(DEFAULT_URL), "application/json");
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the trading bans endpoint
     * @param httpClient the HTTP client to use
     */
    public TrSpkTradingBansProvider(URI uri, HttpClient httpClient) {
        super(
                ListSource.TR_SPK_TRADING_BANS,
                uri,
                "application/json",
                httpClient,
                Duration.ofSeconds(120));
    }

    @Override
    protected List<SanctionedEntity> parseResponse(byte[] body) throws ListIngestionException {
        return parse(body, LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Builds the entities from the API answer.
     *
     * @param body the JSON array of bans
     * @param today the day against which ban lengths are checked
     * @return one entity per banned name with a ban in force
     */
    static List<SanctionedEntity> parse(byte[] body, LocalDate today) {
        JsonNode rows;
        try {
            rows = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse SPK trading bans JSON: " + e.getMessage(),
                    ListSource.TR_SPK_TRADING_BANS,
                    e);
        }
        if (!rows.isArray() || rows.isEmpty()) {
            throw new ListIngestionException(
                    "SPK trading bans answer holds no rows; the API changed",
                    ListSource.TR_SPK_TRADING_BANS);
        }
        Map<String, List<Ban>> byName = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            Ban ban = ban(row);
            if (ban == null || (ban.ends() != null && ban.ends().isBefore(today))) {
                continue;
            }
            byName.computeIfAbsent(ban.name().toUpperCase(TR), k -> new ArrayList<>()).add(ban);
        }
        StableIds ids = new StableIds("tr-spk-");
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<Ban>> e : byName.entrySet()) {
            entities.add(entity(ids.next(e.getKey()), e.getValue()));
        }
        return entities;
    }

    private static Ban ban(JsonNode row) {
        String raw = text(row, "unvan");
        if (raw == null) {
            return null;
        }
        String name = COUNT.matcher(raw).replaceAll("").replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            return null;
        }
        LocalDate date = isoDate(text(row, "kurulKararTarihi"));
        LocalDate ends = null;
        String text = text(row, "aciklama");
        if (text != null && date != null) {
            Matcher m = LENGTH.matcher(text);
            if (m.find()) {
                long n = Long.parseLong(m.group(1));
                ends =
                        m.group(2).toLowerCase(TR).equals("ay")
                                ? date.plusMonths(n)
                                : date.plusYears(n);
            }
        }
        return new Ban(
                name,
                text(row, "pay"),
                text(row, "payKodu"),
                text(row, "kurulKararNo"),
                date,
                ends);
    }

    private static SanctionedEntity entity(String id, List<Ban> bans) {
        Ban first = bans.get(0);
        List<String> remarks = new ArrayList<>();
        LocalDate listed = null;
        for (Ban b : bans) {
            StringBuilder line = new StringBuilder("Trading ban");
            if (b.decisionNo() != null) {
                line.append(", board decision ").append(b.decisionNo());
            }
            if (b.decisionDate() != null) {
                line.append(" of ").append(b.decisionDate());
                if (listed == null || b.decisionDate().isBefore(listed)) {
                    listed = b.decisionDate();
                }
            }
            if (b.ends() != null) {
                line.append(", until ").append(b.ends());
            }
            if (b.share() != null) {
                line.append("; share: ").append(b.share());
                if (b.shareCode() != null) {
                    line.append(" (").append(b.shareCode()).append(')');
                }
            }
            if (!remarks.contains(line.toString())) {
                remarks.add(line.toString());
            }
        }
        EntityType type =
                COMPANY.matcher(first.name()).find() ? EntityType.ENTITY : EntityType.INDIVIDUAL;
        return new SanctionedEntity(
                id,
                type,
                ListSource.TR_SPK_TRADING_BANS,
                new NameInfo(
                        first.name(),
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
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                String.join("\n", remarks),
                List.of(
                        new SanctionsProgram(
                                PROGRAM,
                                "Turkey: trading bans of the Capital Markets Board (SPK)",
                                ListSource.TR_SPK_TRADING_BANS)),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                Instant.now(),
                Set.of(RiskTopic.REGULATORY),
                List.of());
    }

    private static LocalDate isoDate(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
