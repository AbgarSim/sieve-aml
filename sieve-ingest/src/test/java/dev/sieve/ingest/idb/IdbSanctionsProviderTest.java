package dev.sieve.ingest.idb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class IdbSanctionsProviderTest {

    // Rows taken from the real IDB Open Data file (2026-12-17).
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] csv;
        try (InputStream in =
                IdbSanctionsProviderTest.class.getResourceAsStream(
                        "/idb/idb_sanctions_sample.csv")) {
            csv = in.readAllBytes();
        }
        entities = provider().parseResponse(csv);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static IdbSanctionsProvider provider() {
        return new IdbSanctionsProvider(
                URI.create("http://localhost/idb.csv"),
                HttpClient.newHttpClient(),
                Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void shouldDropSanctionsThatHaveEnded() {
        assertThat(entities).hasSize(15);
        assertThat(byName).doesNotContainKeys("Jay Modi");
        assertThat(byName.keySet()).noneMatch(n -> n.startsWith("Liaoning-Efacec"));
    }

    @Test
    void shouldMapIdbOwnSanction() {
        SanctionedEntity e = byName.get("Juan Domingo Tablares Aliaga");
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.listSource()).isEqualTo(ListSource.IDB_SANCTIONS);
        assertThat(e.id()).startsWith("idb-").hasSize(16);
        assertThat(e.nationalities()).containsExactly("Bolivia");
        assertThat(e.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.country()).isEqualTo("Bolivia"));
        assertThat(e.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("IDB"));
        assertThat(e.listingReasons()).containsExactly("Fraud", "Extortion");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(e.remarks())
                .contains("Sanctioned from 2009-07-10, ongoing")
                .contains("IDB sanction: Debarment")
                .contains("Imposed by: Sanctions Committee");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2009-07-10T00:00:00Z"));
    }

    @Test
    void shouldKeepCrossDebarmentSourceAsProgram() {
        SanctionedEntity e = byName.get("Modern Engineers Planners and Consultants Ltd.");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.nationalities()).isEmpty();
        assertThat(e.programs())
                .singleElement()
                .satisfies(
                        p -> {
                            assertThat(p.code()).isEqualTo("WBG cross debarment");
                            assertThat(p.name()).contains("World Bank Group");
                        });
        assertThat(e.remarks())
                .contains("Sanctioned from 2026-12-03 to 2028-05-26")
                .contains("Nationality: Bangladesh")
                .contains("IDB sanction: Debarment w/ conditional release");
    }

    @Test
    void shouldSplitFormerAndOtherNames() {
        assertThat(aliases("Multistar Holdings Limited"))
                .containsExactly("Multi-Con Systems PTE Ltd.");
        assertThat(aliases("Xinjinzhu Municipal Landscaping Engineering Co., Ltd."))
                .containsExactly("Henan Xinjinzhu Landscaping Engineering Co., Ltd.");
        assertThat(aliases("Laxminarayan Mallick"))
                .containsExactly("Laxmi Narayan Construction", "Laxminarayan Construction");
        assertThat(aliases("Ecograph LLC")).containsExactly("Ecography Company", "Ecograph");
        assertThat(aliases("IG-TOGO Sarl")).containsExactly("IG-TOGO");
        assertThat(aliases("Flowbird Société par Actions Simplifiée"))
                .containsExactly("Parkeon Société par Actions Simplifiée");
        assertThat(aliases("Zhejiang Jiangneng Construction Co., Ltd."))
                .containsExactly("浙江江能建设有限公司");
        assertThat(
                        byName.get("Zhejiang Jiangneng Construction Co., Ltd.")
                                .aliases()
                                .get(0)
                                .strength())
                .isEqualTo(NameStrength.STRONG);
    }

    @Test
    void shouldTakeNumbersAndPlacesOutOfNames() {
        SanctionedEntity baxodir = byName.get("Baxodir Log’on Teksil");
        assertThat(baxodir.aliases()).isEmpty();
        assertThat(baxodir.identifiers())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.type()).isEqualTo(IdentifierType.TAX_ID);
                            assertThat(i.value()).isEqualTo("304332224");
                        });
        assertThat(aliases("Construtora OAS LLC")).isEmpty();
        assertThat(byName).containsKey("Patrick Alozie Onwuka");
    }

    @Test
    void shouldMarkBracketedShortNamesWeak() {
        NameInfo shortName = byName.get("Ecograph LLC").aliases().get(1);
        assertThat(shortName.strength()).isEqualTo(NameStrength.WEAK);
        NameInfo other = byName.get("Ecograph LLC").aliases().get(0);
        assertThat(other.strength()).isEqualTo(NameStrength.STRONG);
    }

    @Test
    void shouldStripHonorificsAndDropShortReferencesForPeople() {
        SanctionedEntity lee = byName.get("Peter Lee");
        assertThat(lee.primaryName().title()).isEqualTo("Mr.");
        assertThat(aliases("Peter Lee")).containsExactly("Li Yi");
        assertThat(aliases("Mousa Mahdi Makawi")).isEmpty();
    }

    @Test
    void shouldKeepIdsStableAcrossReads() throws Exception {
        List<SanctionedEntity> again =
                provider()
                        .parseResponse(
                                getClass()
                                        .getResourceAsStream("/idb/idb_sanctions_sample.csv")
                                        .readAllBytes());
        assertThat(again)
                .extracting(SanctionedEntity::id)
                .containsExactlyElementsOf(entities.stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldFailWhenLayoutChanges() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "Name,Kind\nX,Firm\n"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout changed");
    }

    private static List<String> aliases(String name) {
        return byName.get(name).aliases().stream().map(NameInfo::fullName).toList();
    }
}
