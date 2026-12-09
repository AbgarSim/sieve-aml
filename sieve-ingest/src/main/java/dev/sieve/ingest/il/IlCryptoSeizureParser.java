package dev.sieve.ingest.il;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the NBCTF content API's cryptocurrency wallet records into Sieve records.
 *
 * <p>Each wallet record becomes a {@link EntityType#CRYPTO_WALLET} named by its address (or, for an
 * account at an exchange, by the exchange and account number), with a {@link
 * IdentifierType#CRYPTO_ADDRESS} identifier whose remarks hold the currency or exchange. Each
 * designated operative or organisation a wallet record names becomes a person or organisation
 * record of this list, enriched from the operative and organisation records when those were
 * fetched. The holder carries an {@link RelationType#OWNERSHIP} relation to each of its wallets and
 * each wallet a {@link RelationType#LINKED} relation back, both with the role {@value
 * #HOLDER_ROLE}, as for OFAC's wallets. A wallet whose record names nobody stays a wallet with no
 * link: Sieve never infers a holder.
 *
 * <p>Ids are {@code il-crypto-} followed by the address (characters other than letters and digits
 * become {@code -}) for wallets, and {@code il-crypto-holder-} followed by the API's record id for
 * holders.
 */
final class IlCryptoSeizureParser {

    static final String HOLDER_ROLE = "holder";
    static final String WALLET_PREFIX = "il-crypto-";
    static final String HOLDER_PREFIX = "il-crypto-holder-";

    static final SanctionsProgram PROGRAM =
            new SanctionsProgram(
                    "IL crypto seizure",
                    "Administrative seizure of cryptocurrency under Israel's Counter-Terrorism Law,"
                            + " 2016",
                    ListSource.IL_NBCTF_CRYPTO);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private IlCryptoSeizureParser() {}

    /**
     * Parses the API responses.
     *
     * @param wallets the wallet records, required
     * @param operatives the operative records, or {@code null} when unavailable
     * @param organisations the organisation records, or {@code null} when unavailable
     * @param now the fetch time, used as the records' last update when the API gives none
     * @return wallets in API order, then their holders
     * @throws ListIngestionException if the wallet response cannot be read
     */
    static List<SanctionedEntity> parse(
            byte[] wallets, byte[] operatives, byte[] organisations, Instant now)
            throws ListIngestionException {
        JsonNode items = items(wallets, true);
        Map<String, JsonNode> people = byId(operatives);
        Map<String, JsonNode> orgs = byId(organisations);

        List<SanctionedEntity> result = new ArrayList<>();
        Map<String, Holder> holders = new LinkedHashMap<>();
        Set<String> walletIds = new HashSet<>();

        for (JsonNode item : items) {
            JsonNode p = item.path("properties");
            String value = text(p, "walletAddress");
            if (value == null) {
                value = text(item, "name");
            }
            if (value == null) {
                continue;
            }
            String slug = value.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "");
            String id = WALLET_PREFIX + slug;
            for (int n = 2; !walletIds.add(id); n++) {
                id = WALLET_PREFIX + slug + "-" + n;
            }
            String kind = kind(text(p, "coinType"));
            boolean account = value.matches("\\d+");
            String name =
                    account
                            ? (kind != null && kind.endsWith(" account")
                                            ? kind
                                            : "Exchange account")
                                    + " "
                                    + value
                            : value;

            List<Relation> links = new ArrayList<>();
            List<String> holderNames = new ArrayList<>();
            for (String field : List.of("designatedOperatives", "designatedOrganizations")) {
                boolean person = field.equals("designatedOperatives");
                for (JsonNode ref : p.path(field)) {
                    String refId = text(ref, "id");
                    String refName = text(ref, "name");
                    if (refId == null || refName == null) {
                        continue;
                    }
                    Holder holder =
                            holders.computeIfAbsent(
                                    refId,
                                    k ->
                                            new Holder(
                                                    k,
                                                    refName,
                                                    person,
                                                    (person ? people : orgs).get(k)));
                    holder.wallets.add(id);
                    links.add(
                            new Relation(
                                    RelationType.LINKED,
                                    HOLDER_PREFIX + refId,
                                    HOLDER_ROLE,
                                    null,
                                    null,
                                    null));
                    holderNames.add(holder.name());
                }
            }

            String remarks =
                    (account ? "Account at an exchange" : "Cryptocurrency wallet")
                            + (kind == null || account ? "" : " (" + kind + ")")
                            + " ordered seized by Israel (NBCTF)"
                            + (holderNames.isEmpty()
                                    ? "; the published order names no holder"
                                    : "; held by " + String.join(", ", holderNames));
            result.add(
                    new SanctionedEntity(
                            id,
                            EntityType.CRYPTO_WALLET,
                            ListSource.IL_NBCTF_CRYPTO,
                            name(name),
                            List.of(),
                            List.of(),
                            List.of(
                                    new Identifier(
                                            IdentifierType.CRYPTO_ADDRESS, value, null, kind)),
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            remarks,
                            List.of(PROGRAM),
                            null,
                            instant(text(item, "updateDate"), now),
                            Set.of(RiskTopic.SANCTION),
                            List.copyOf(links)));
        }
        for (Holder holder : holders.values()) {
            result.add(holder.toEntity(now));
        }
        return result;
    }

    /** Turns the API's currency or exchange label into English. */
    static String kind(String coinType) {
        if (coinType == null || coinType.equalsIgnoreCase("Unknown")) {
            return null;
        }
        if (coinType.startsWith("חשבון ")) {
            return coinType.substring("חשבון ".length()).strip() + " account";
        }
        return coinType;
    }

    private static final class Holder {
        final String apiId;
        final String refName;
        final boolean person;
        final JsonNode record;
        final List<String> wallets = new ArrayList<>();

        Holder(String apiId, String refName, boolean person, JsonNode record) {
            this.apiId = apiId;
            this.refName = refName;
            this.person = person;
            this.record = record;
        }

        JsonNode props() {
            return record == null ? MAPPER.createObjectNode() : record.path("properties");
        }

        String name() {
            String full = text(props(), person ? "fullName" : "organizationName");
            return full != null ? full : refName.replaceAll("\\s*\\(\\d+\\)$", "");
        }

        SanctionedEntity toEntity(Instant now) {
            JsonNode p = props();
            List<NameInfo> aliases = new ArrayList<>();
            for (JsonNode alt : p.path("alternativeNames")) {
                String a = alt.isTextual() ? alt.asText().strip() : null;
                if (a != null && !a.isEmpty() && !a.equals(name())) {
                    aliases.add(
                            new NameInfo(
                                    a,
                                    null,
                                    null,
                                    null,
                                    null,
                                    NameType.AKA,
                                    NameStrength.STRONG,
                                    null));
                }
            }
            List<LocalDate> dobs = new ArrayList<>();
            for (JsonNode d : p.path("datesOfBirth")) {
                LocalDate dob = date(text(d.path("properties"), "date"));
                if (dob != null && !dobs.contains(dob)) {
                    dobs.add(dob);
                }
            }
            List<Identifier> ids = new ArrayList<>();
            for (JsonNode d : p.path("identificationDocuments")) {
                JsonNode dp = d.path("properties");
                String number = known(text(dp, "identificationNumber"));
                if (number != null) {
                    ids.add(
                            new Identifier(
                                    IdentifierType.NATIONAL_ID,
                                    number,
                                    known(text(dp, "country")),
                                    known(text(dp, "documentType"))));
                }
            }
            for (JsonNode d : p.path("passportDetails")) {
                String number = known(text(d.path("properties"), "passportNumber"));
                if (number != null) {
                    ids.add(new Identifier(IdentifierType.PASSPORT, number, null, null));
                }
            }
            String corp = known(text(p, "corporationID"));
            if (corp != null) {
                ids.add(new Identifier(IdentifierType.REGISTRATION_NUMBER, corp, null, null));
            }

            boolean cancelled = "Cancelled".equalsIgnoreCase(text(p, "status"));
            StringBuilder remarks =
                    new StringBuilder("Named by Israel's NBCTF as holder of ")
                            .append(wallets.size())
                            .append(
                                    wallets.size() == 1
                                            ? " seized cryptocurrency wallet"
                                            : " seized cryptocurrency wallets");
            String temporary = text(p, "temporaryDesignationDate");
            String permanent = text(p, "permanentDesignationDate");
            if (permanent != null) {
                remarks.append("; designated on ")
                        .append(permanent.substring(0, Math.min(10, permanent.length())));
            } else if (temporary != null) {
                remarks.append("; temporarily designated on ")
                        .append(temporary.substring(0, Math.min(10, temporary.length())));
            }
            String cancelledOn = text(p, "cancellationDate");
            if (cancelled) {
                remarks.append("; Israel cancelled the designation")
                        .append(
                                cancelledOn == null
                                        ? ""
                                        : " on "
                                                + cancelledOn.substring(
                                                        0, Math.min(10, cancelledOn.length())));
            }

            List<Relation> relations = new ArrayList<>();
            for (String wallet : wallets) {
                relations.add(
                        new Relation(
                                RelationType.OWNERSHIP, wallet, HOLDER_ROLE, null, null, null));
            }
            return new SanctionedEntity(
                    HOLDER_PREFIX + apiId,
                    person ? EntityType.INDIVIDUAL : EntityType.ORGANIZATION,
                    ListSource.IL_NBCTF_CRYPTO,
                    IlCryptoSeizureParser.name(name()),
                    List.copyOf(aliases),
                    List.of(),
                    List.copyOf(ids),
                    List.of(),
                    List.of(),
                    List.copyOf(dobs),
                    List.of(),
                    remarks.toString(),
                    List.of(PROGRAM),
                    null,
                    record == null ? now : instant(text(record, "updateDate"), now),
                    Set.of(cancelled ? RiskTopic.SANCTION_LINKED : RiskTopic.SANCTION),
                    List.copyOf(relations));
        }
    }

    private static NameInfo name(String full) {
        return new NameInfo(
                full, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null);
    }

    private static JsonNode items(byte[] body, boolean required) throws ListIngestionException {
        try {
            JsonNode items = MAPPER.readTree(body).path("items");
            if (!items.isArray()) {
                throw new ListIngestionException(
                        "IL NBCTF crypto response has no items", ListSource.IL_NBCTF_CRYPTO);
            }
            return items;
        } catch (IOException e) {
            throw new ListIngestionException(
                    "Failed to parse the IL NBCTF crypto response: " + e.getMessage(),
                    ListSource.IL_NBCTF_CRYPTO,
                    e);
        }
    }

    private static Map<String, JsonNode> byId(byte[] body) {
        Map<String, JsonNode> map = new HashMap<>();
        if (body == null) {
            return map;
        }
        try {
            for (JsonNode item : items(body, false)) {
                String id = text(item, "id");
                if (id != null) {
                    map.put(id, item);
                }
            }
        } catch (ListIngestionException e) {
            // holder details are optional
        }
        return map;
    }

    private static String known(String value) {
        return value == null || value.equalsIgnoreCase("Unknown") ? null : value;
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Instant instant(String value, Instant fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) {
            return null;
        }
        String text = value.asText().strip();
        return text.isEmpty() ? null : text;
    }
}
