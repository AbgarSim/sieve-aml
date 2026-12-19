package dev.sieve.ingest.uscbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UsCbpWroProviderTest {

    // Header and 18 of the 69 rows of withhold-release-orders-findings-fy27-2026-12-16_1.csv, read
    // in the browser on 2026-12-19 and kept byte for byte (including its 0xA0 Windows-1252 bytes).
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] csv;
        try (InputStream in =
                UsCbpWroProviderTest.class.getResourceAsStream("/us_cbp_wro_sample.csv")) {
            csv = in.readAllBytes();
        }
        entities = provider().parseResponse(csv);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(),
                                        Function.identity(),
                                        (a, b) -> a));
    }

    private static UsCbpWroProvider provider() {
        return new UsCbpWroProvider(
                URI.create("http://localhost/document/stats/withhold-release-orders-findings"),
                HttpClient.newHttpClient());
    }

    @Test
    void shouldReadOneRecordForEachPartyNamedInActiveOrders() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "State Penitentiary, Ciudad Victoria, Tamaulipas, Mexico",
                        "Xiang-Yang Machinery Plant",
                        "Yunnan Machinery",
                        "Fuchu Prison",
                        "Union Kogyo Co., Ltd.",
                        "Nanhu Tree Farm, Zhejiang Sanmei Tea Co., Ltd.",
                        "Imaizumi Tea Manufacturing & Trading Co., Ltd.",
                        "Kumar Carpet Pvt.",
                        "Singhe Carpet Pvt., Ltd.",
                        "Norsang Carpet Industries Pvt., Ltd.",
                        "Annapurna Carpet",
                        "Everest Carpet",
                        "Valley Carpet",
                        "K.K. Carpet Industries",
                        "Tangshan Sanyou Group",
                        "Da Wang",
                        "Xinjiang Production and Construction Corporation",
                        "Dalian Ocean Fishing Co. Ltd.",
                        "Shanghai Select Safety Products Company, Limited",
                        "Mitra Aneka Rezeki");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("us-cbp-wro-");
                            assertThat(e.topics()).containsExactly(RiskTopic.EXPORT_CONTROL);
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldLeaveOutInactiveOrdersAndOrdersOnGoodsFromACountry() {
        assertThat(byName)
                .doesNotContainKeys("Kingtom Aluminio S.R.L.", "Giant Manufacturing Co., Ltd.");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .noneMatch(n -> n.contains("Turkmenistan") || n.contains("Malawi"))
                .noneMatch(n -> n.contains("Kathmandu"));
    }

    @Test
    void shouldMergeTheOrderAndTheFindingOnOneParty() {
        SanctionedEntity yunnan = byName.get("Yunnan Machinery");
        assertThat(yunnan.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Golden Horse (JinMa) Diesel Factory", "Yunnan 1st Prison");
        assertThat(yunnan.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("US-CBP-WRO", "US-CBP-FINDING");
        assertThat(yunnan.listingReasons())
                .containsExactly(
                        "WRO 1991-11-14: Diesel Engines (Active)",
                        "Finding 1992-03-18: Diesel Engines (Active)");
        assertThat(yunnan.listedDate()).isEqualTo(Instant.parse("1991-11-14T00:00:00Z"));
        assertThat(yunnan.remarks()).startsWith("Country of the order: China");
    }

    @Test
    void shouldReadAFishingVesselAsAVesselWithItsFederalRegisterFinding() {
        SanctionedEntity vessel = byName.get("Da Wang");
        assertThat(vessel.entityType()).isEqualTo(EntityType.VESSEL);
        assertThat(vessel.vessel()).isNotNull();
        assertThat(vessel.vessel().type()).isEqualTo("Fishing vessel");
        assertThat(vessel.links())
                .extracting(l -> l.kind())
                .containsExactly(LinkKind.SOURCE_PAGE, LinkKind.LEGAL_ACT);
        assertThat(vessel.links().get(1).url()).startsWith("https://www.federalregister.gov/");
        assertThat(vessel.remarks()).doesNotContain("Country of the order");
    }

    @Test
    void shouldReadTheOwnerOfFishingVesselsAsTheParty() {
        SanctionedEntity owner = byName.get("Dalian Ocean Fishing Co. Ltd.");
        assertThat(owner.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(owner.remarks()).contains("Owner of the fishing vessels named in the order");
    }

    @Test
    void shouldKeepSubsidiariesAndPlacesInTheRemarksWhenWrittenAfterTheName() {
        assertThat(byName.get("Xinjiang Production and Construction Corporation").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("XPCC");
        assertThat(byName.get("Xinjiang Production and Construction Corporation").remarks())
                .contains("Order also covers: and its subordinates");
        assertThat(byName.get("Shanghai Select Safety Products Company, Limited").remarks())
                .contains("Select (Nantong) Safety Products Co. Limited");
        assertThat(byName.get("Imaizumi Tea Manufacturing & Trading Co., Ltd.").remarks())
                .contains("Location given in the order: Nagoya, Japan");
        assertThat(byName.get("Mitra Aneka Rezeki").remarks())
                .contains("Location given in the order: Kubu Raya, West Kalimantan");
    }

    @Test
    void shouldKeepTheRemarksThatSayWhoWasRemovedFromAPartlyModifiedOrder() {
        assertThat(byName.get("Annapurna Carpet").listingReasons())
                .containsExactly("WRO 1998-07-21: Carpets, Hand-Knotted Wool (Partially Modified)");
        assertThat(byName.get("Annapurna Carpet").remarks())
                .contains("Annapurna Carpet removed from the order, 7/23/2021");
    }

    @Test
    void shouldSplitTwoCompaniesJoinedByAndButNotCommasInsideOneName() {
        // Entity fields of other rows of the same file.
        assertThat(
                        UsCbpWroProvider.parts(
                                "Yili Zhuowan Garment Manufacturing Co., Ltd. and Baoding LYSZD"
                                        + " Trade and Business Co., Ltd."))
                .containsExactly(
                        "Yili Zhuowan Garment Manufacturing Co., Ltd.",
                        "Baoding LYSZD Trade and Business Co., Ltd.");
        assertThat(
                        UsCbpWroProvider.parts(
                                "Agropecuarios Tom S.A. de C.V. and Horticola Tom S.A. de C.V. and"
                                        + " their subsidiaries"))
                .containsExactly(
                        "Agropecuarios Tom S.A. de C.V.",
                        "Horticola Tom S.A. de C.V. and their subsidiaries");
        assertThat(
                        UsCbpWroProvider.parts(
                                "Inner Mongolia Hengzheng Group Baoanzhao Agriculture, Industry,"
                                        + " and Trade Co., Ltd."))
                .containsExactly(
                        "Inner Mongolia Hengzheng Group Baoanzhao Agriculture, Industry, and"
                                + " Trade Co., Ltd.");
        assertThat(UsCbpWroProvider.parts("Xinjiang Junggar Cotton and Linen Co., Ltd."))
                .containsExactly("Xinjiang Junggar Cotton and Linen Co., Ltd.");
    }

    @Test
    void shouldFindTheCsvLinkOnTheDatasetPage() {
        String html =
                "<a href=\"/sites/default/files/2026-12/withhold-release-orders-findings-fy27-2026-12-16_1.csv\">"
                        + "Withhold Release Orders &amp; Findings 12.16.2026</a>";
        assertThat(UsCbpWroProvider.csvLink(html))
                .isEqualTo(
                        "/sites/default/files/2026-12/withhold-release-orders-findings-fy27-2026-12-16_1.csv");
        assertThat(UsCbpWroProvider.csvLink("<a href=\"/other.pdf\">x</a>")).isNull();
    }

    @Test
    void shouldReadWindowsBytesWhenTheFileIsNotUtf8() {
        assertThat(UsCbpWroProvider.decode(new byte[] {'a', (byte) 0xA0, 'b'}))
                .isEqualTo("a\u00a0b");
        assertThat(UsCbpWroProvider.decode("é".getBytes(StandardCharsets.UTF_8))).isEqualTo("é");
    }

    @Test
    void shouldFailWhenTheLayoutChanges() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "Date,Name\n2020-01-01,X\n"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("effective date");
    }
}
