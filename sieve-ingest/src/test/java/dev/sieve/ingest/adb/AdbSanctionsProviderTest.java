package dev.sieve.ingest.adb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AdbSanctionsProviderTest {

    // Records taken from the ADB published-list API (2026-12-19), read in the browser.
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byId;

    @BeforeAll
    static void parseSample() throws Exception {
        entities = provider().parseResponse(sample());
        byId =
                entities.stream()
                        .collect(Collectors.toMap(SanctionedEntity::id, Function.identity()));
    }

    private static byte[] sample() throws Exception {
        try (InputStream in =
                AdbSanctionsProviderTest.class.getResourceAsStream("/adb_sanctions_sample.json")) {
            return in.readAllBytes();
        }
    }

    private static AdbSanctionsProvider provider() {
        return new AdbSanctionsProvider(
                URI.create("http://localhost/published-list"),
                HttpClient.newHttpClient(),
                Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC));
    }

    private static SanctionedEntity entity(String adbId) {
        return byId.get("adb-" + adbId);
    }

    private static List<String> aliasNames(SanctionedEntity entity) {
        return entity.aliases().stream().map(NameInfo::fullName).toList();
    }

    @Test
    void shouldLeaveOutSanctionWhenLapseDateHasPassed() {
        // 14 records; Nguyen Phuong Quy's sanction lapsed on 2026-12-14
        assertThat(entities).hasSize(13);
        assertThat(entity("6b1a8575f14682a9b9179958")).isNull();
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).startsWith("adb-"));
    }

    @Test
    void shouldParseFirmWhenRecordIsComplete() {
        SanctionedEntity hebei = entity("6b1a8575f14682a9b9178a10");
        assertThat(hebei.listSource()).isEqualTo(ListSource.ADB_SANCTIONS);
        assertThat(hebei.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(hebei.primaryName().fullName())
                .isEqualTo("Hebei Construction Group Corporation Limited Cambodia Branch");
        assertThat(hebei.aliases()).hasSize(1);
        assertThat(hebei.aliases().get(0).fullName())
                .isEqualTo("សាខាក្រុមហ៊ុន ហឺបី ខនស្ត្រាក់សិន គ្រុប ខបភើរេសិន");
        assertThat(hebei.aliases().get(0).strength()).isEqualTo(NameStrength.STRONG);
        assertThat(hebei.identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER, "0055729", "Cambodia", null));
        assertThat(hebei.addresses())
                .extracting(Address::fullAddress)
                .containsExactly("Jinbian City");
        assertThat(hebei.nationalities()).isEmpty();
        assertThat(hebei.programs()).hasSize(1);
        assertThat(hebei.programs().get(0).code()).isEqualTo("Accepted Proposed Sanction");
        assertThat(hebei.listingReasons()).containsExactly("Affiliate of a debarred entity");
        assertThat(hebei.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(hebei.listedDate()).isEqualTo(Instant.parse("2024-07-22T00:00:00Z"));
        assertThat(hebei.remarks())
                .contains("Sanctioned from 2024-07-22 to 2027-07-22")
                .contains("Nationality: Cambodia")
                .contains("Last changed: 2024-07-31");
    }

    @Test
    void shouldTurnNameAroundWhenPersonIsWrittenFamilyNameFirst() {
        SanctionedEntity rushchak = entity("6b1a8575f14682a9b917892e");
        assertThat(rushchak.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(rushchak.primaryName().fullName()).isEqualTo("VALERIY RUSHCHAK");
        assertThat(rushchak.primaryName().givenName()).isEqualTo("VALERIY");
        assertThat(rushchak.primaryName().familyName()).isEqualTo("RUSHCHAK");
        assertThat(rushchak.primaryName().title()).isEqualTo("MR.");
        // "Non ADB Member Country *2" names no country
        assertThat(rushchak.nationalities()).isEmpty();
        assertThat(rushchak.remarks()).contains("Sanctioned from 2014-11-28, until further notice");
    }

    @Test
    void shouldReadAliasesWhenNameHasBracketedOtherNames() {
        SanctionedEntity alam = entity("6b1a8575f14682a9b91793d7");
        assertThat(alam.primaryName().fullName()).isEqualTo("Mohammed Alam");
        assertThat(aliasNames(alam)).containsExactly("Mohammad Alam", "Md. Alam");
        assertThat(alam.nationalities()).containsExactly("Bangladesh");
        assertThat(alam.remarks()).contains("Sanctioned from 2024-11-25, indefinitely");

        SanctionedEntity hongsheng = entity("6b1a8575f14682a9b91789e1");
        assertThat(hongsheng.primaryName().fullName())
                .isEqualTo("Hongsheng Jianye Investment Group Co., Ltd.");
        assertThat(aliasNames(hongsheng))
                .containsExactly(
                        "Hongsheng Construction Investment Group Co. Ltd.",
                        "Jiangxi Hongsheng Construction Group Co., Ltd.",
                        "宏盛建业投资集团有限公司",
                        "江西宏盛建业投资集团有限公司");
        assertThat(hongsheng.identifiers())
                .extracting(Identifier::value)
                .containsExactly("91361122615315079");
        assertThat(hongsheng.addresses()).hasSize(4);

        SanctionedEntity lee = entity("6b1a8575f14682a9b9179d20");
        assertThat(lee.primaryName().fullName()).isEqualTo("PETER LEE");
        assertThat(aliasNames(lee)).containsExactly("LI YI", "李义");
        assertThat(lee.aliases().get(1).script()).isEqualTo(ScriptType.CJK);
    }

    @Test
    void shouldReadNativeScriptNamesWhenOtherNameHoldsThem() {
        SanctionedEntity sharifov = entity("6b1a8575f14682a9b9179c93");
        assertThat(sharifov.primaryName().fullName()).isEqualTo("Jamshed SHARIFOV");
        assertThat(aliasNames(sharifov))
                .containsExactly("Джамшед Шарифов", "Dzhamshed Abdulamidovich Sharifov");
        assertThat(sharifov.aliases().get(0).script()).isEqualTo(ScriptType.CYRILLIC);
        assertThat(sharifov.addresses())
                .extracting(Address::fullAddress)
                .containsExactly(
                        "21/12-5, Dekhoti str., Dushanbe, Tajikistan",
                        "18, Lenin str., Rudaki district, Tajikistan");

        SanctionedEntity tuan = entity("6b1a8575f14682a9b9178905");
        assertThat(tuan.primaryName().fullName()).isEqualTo("Luu Duc TUAN");
        assertThat(aliasNames(tuan)).containsExactly("LÝU ÐỨC TUÂN");

        SanctionedEntity tengwangge = entity("6b1a8575f14682a9b9179169");
        assertThat(aliasNames(tengwangge))
                .containsExactly(
                        "滕王阁建工集团股份有限公司",
                        "Jiangxi Tengwangge Construction Engineering Group. Co. Ltd.");
    }

    @Test
    void shouldKeepDescriptionInRemarksWhenOtherNameIsNoName() {
        SanctionedEntity chim = entity("6b1a8575f14682a9b9179c9e");
        assertThat(chim.primaryName().fullName()).isEqualTo("Chamroeun CHIM");
        assertThat(chim.aliases()).isEmpty();
        assertThat(chim.remarks())
                .contains(
                        "Other name: CHIM Chamroeun is the sole registered director of Chhuong Sing"
                                + " Engineering & Design Co., Ltd.");
    }

    @Test
    void shouldReadNumberAndPlaceWhenBracketsHoldThem() {
        // The bracket is never closed in the published name
        SanctionedEntity chasha = entity("6b1a8575f14682a9b9178e43");
        assertThat(chasha.primaryName().fullName()).isEqualTo("CHASHA LANDS PVT. LTD.");
        assertThat(chasha.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        tuple(IdentifierType.REGISTRATION_NUMBER, "U45400DL2011PTC216145"));
        assertThat(chasha.listingReasons())
                .containsExactly("Cross-Debarment: WB", "Affiliate of a cross debarred entity");

        // "(TAMBOV)" is the town in the address, not another name; repeated addresses count once
        SanctionedEntity ural = entity("6b1a8575f14682a9b9178fdf");
        assertThat(ural.primaryName().fullName()).isEqualTo("URALKOTLOSERVICE PKF ZAO");
        assertThat(aliasNames(ural))
                .containsExactly(
                        "UralKotloservice Commercial Production Firm Closed Joint-Stock Co.");
        assertThat(ural.addresses()).hasSize(4);
        assertThat(ural.addresses().get(0).fullAddress())
                .isEqualTo("7A SHIROKAYA STREET, 392000, TAMBOV RUSSIAN FEDERATION");
    }

    @Test
    void shouldReadEveryPageAgainWhenPassFindsNewRecords() throws Exception {
        // 250 records; the first pass misses record 7 and repeats record 8 in its place
        List<List<JsonNode>> passes = new ArrayList<>();
        for (int pass = 0; pass < 3; pass++) {
            List<JsonNode> order = new ArrayList<>();
            for (int i = 0; i < 250; i++) {
                order.add(record(pass == 0 && i == 7 ? 8 : i));
            }
            passes.add(order);
        }
        int[] reads = {0};
        List<JsonNode> all =
                AdbSanctionsProvider.readAll(
                        offset -> {
                            int pass = Math.min(reads[0]++ / 3, 2);
                            List<JsonNode> order = passes.get(pass);
                            ObjectNode page = MAPPER.createObjectNode();
                            page.putObject("meta").put("totalItems", 250);
                            ArrayNode data = page.putArray("data");
                            order.subList(offset, Math.min(offset + 100, 250)).forEach(data::add);
                            return page;
                        });

        assertThat(all).hasSize(250);
        // Pass 1 misses one record, pass 2 finds it, pass 3 finds nothing new and ends the read
        assertThat(reads[0]).isEqualTo(9);
    }

    @Test
    void shouldFailWhenResponseHasNoData() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "{\"meta\":{}}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no 'data' array");
    }

    private static JsonNode record(int i) {
        ObjectNode record = MAPPER.createObjectNode();
        record.put("id", "r" + i);
        record.putObject("attributes").put("entityType", "Firm").put("name", "Firm " + i);
        return record;
    }
}
