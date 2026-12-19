package dev.sieve.ingest.afdb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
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
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AfdbDebarredProviderTest {

    // Rows taken from the AfDB JSON feed (2026-12-19), read in the browser.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] json;
        try (InputStream in =
                AfdbDebarredProviderTest.class.getResourceAsStream("/afdb_debarred_sample.json")) {
            json = in.readAllBytes();
        }
        entities = provider().parseResponse(json);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static AfdbDebarredProvider provider() {
        return new AfdbDebarredProvider(
                URI.create("http://localhost/debarred-entities-json-feed"),
                HttpClient.newHttpClient(),
                Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC));
    }

    private static List<String> aliasNames(String name) {
        return byName.get(name).aliases().stream().map(NameInfo::fullName).toList();
    }

    @Test
    void shouldLeaveOutRowWhenEndDateHasPassedAndRowIsNotOngoing() {
        // 17 rows; "Jean Charles And Co / Apec" ended on 2026-11-11 with no note
        assertThat(entities).hasSize(16);
        assertThat(byName).doesNotContainKey("Jean Charles And Co / Apec");
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.id()).matches("afdb-[0-9a-f]{12}"))
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldKeepRowWhenEndDateHasPassedButRowIsOngoing() {
        SanctionedEntity tith = byName.get("Tith Voeurn");
        assertThat(tith).isNotNull();
        assertThat(tith.remarks())
                .isEqualTo("Debarred from 2012-02-07 to 2016-02-06, marked ongoing");
        assertThat(byName.get("A K M Shahid Ullah").remarks())
                .isEqualTo("Debarred from 2020-05-25, marked indefinite");
    }

    @Test
    void shouldParseFirmWhenRowIsComplete() {
        SanctionedEntity hangzhou = byName.get("Hangzhou Fuchuan Electric Equipment Co Ltd");
        assertThat(hangzhou.listSource()).isEqualTo(ListSource.AFDB_DEBARRED);
        assertThat(hangzhou.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(aliasNames("Hangzhou Fuchuan Electric Equipment Co Ltd"))
                .containsExactly("Hangzhou Fuchuan Electric Power Equipment Co Ltd");
        assertThat(hangzhou.addresses())
                .extracting(Address::country)
                .containsExactly("People’s Republic of China");
        assertThat(hangzhou.nationalities()).isEmpty();
        assertThat(hangzhou.programs()).hasSize(1);
        assertThat(hangzhou.programs().get(0).code()).isEqualTo("DEBARMENT: AFDB");
        assertThat(hangzhou.programs().get(0).name())
                .isEqualTo("African Development Bank Group debarment");
        assertThat(hangzhou.listingReasons()).containsExactly("DEBARMENT: AFDB");
        assertThat(hangzhou.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(hangzhou.listedDate()).isEqualTo(Instant.parse("2025-10-27T00:00:00Z"));
        assertThat(hangzhou.remarks())
                .contains("Debarred from 2025-10-27 to 2028-10-26")
                .contains("Nationality: People’s Republic of China");
    }

    @Test
    void shouldNameBankWhenRowIsCrossDebarment() {
        SanctionedEntity global = byName.get("Global Technology Solutions Inc");
        assertThat(global.programs().get(0).code()).isEqualTo("CROSS-DEBARMENT: WBG");
        assertThat(global.programs().get(0).name())
                .isEqualTo("World Bank Group debarment (cross-debarment)");
        assertThat(byName.get("Black Forest d.o.o. Sarajevo").programs().get(0).code())
                .isEqualTo("CROSS-DEBARMENT: EBRD");
    }

    @Test
    void shouldReadOtherNamesWhenNameHasThem() {
        assertThat(aliasNames("Construcciones Del Siglo 21 S.A.S."))
                .containsExactly("Siglo 21", "Constructora Fajardo Nieto Ltda");
        assertThat(aliasNames("Qi Technologies"))
                .containsExactly(
                        "Sao Bac Dau Technology Service Joint Stock Company", "SBD Service");
        assertThat(aliasNames("Jiangxi Mingzheng Intelligent Electrical Co Ltd"))
                .containsExactly("江西明正智能电气有限公司");
        assertThat(aliasNames("Tuan Hung Ltd")).containsExactly("Công Ty TNHH Tuấn Hưng");
        // "(Nigeria)" inside the name stays; a one-word alias is weak
        SanctionedEntity kenoster = byName.get("Kenoster (Nigeria) Limited");
        assertThat(kenoster.aliases()).hasSize(1);
        assertThat(kenoster.aliases().get(0).fullName()).isEqualTo("Kenoster");
        assertThat(kenoster.aliases().get(0).strength()).isEqualTo(NameStrength.WEAK);
    }

    @Test
    void shouldTakeTitleOffWhenPersonHasOne() {
        SanctionedEntity sharifov = byName.get("Jamshed Sharifov");
        assertThat(sharifov.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(sharifov.primaryName().title()).isEqualTo("Mr");
        assertThat(sharifov.nationalities()).containsExactly("Tajikistan");
        assertThat(sharifov.addresses()).isEmpty();
        assertThat(aliasNames("Jamshed Sharifov"))
                .containsExactly(
                        "Джамшед Шарифов",
                        "Dzhamshed Abdulamidovich Sharifov",
                        "Чамшед Абдуламидович Шарифов");
        assertThat(sharifov.aliases().get(0).script()).isEqualTo(ScriptType.CYRILLIC);

        assertThat(aliasNames("Maurence Anguh")).containsExactly("Anguh");
        assertThat(aliasNames("PEDRO CESAR LAZO MONTEJO"))
                .containsExactly("PEDRO CÉSAR LAZO MONTEJO");
    }

    @Test
    void shouldDecodeHtmlEntitiesWhenFeedKeepsThem() {
        assertThat(byName).containsKey("Hebei Construction Group Corporation Limited Xi'an Branch");
        assertThat(aliasNames("BAIRD & ASSOCIATES S.A.")).containsExactly("BAIRD & ASSOCIATES");
        // A note about the firm is not a name, and stays in the remarks
        SanctionedEntity blackForest = byName.get("Black Forest d.o.o. Sarajevo");
        assertThat(blackForest.aliases()).isEmpty();
        assertThat(blackForest.remarks())
                .contains(
                        "Name as published: Black Forest d.o.o. Sarajevo"
                                + " (*Controlled Entity by Mr. Mirza Resic)");
    }

    @Test
    void shouldFailWhenFeedIsNotArray() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "{\"error\":1}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("not a JSON array");
    }
}
