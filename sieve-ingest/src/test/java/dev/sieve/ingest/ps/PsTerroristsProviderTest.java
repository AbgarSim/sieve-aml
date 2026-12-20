package dev.sieve.ingest.ps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PsTerroristsProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PsTerroristsProviderTest.class.getResourceAsStream("/ps_terrorists_sample.xls")) {
            return new PsTerroristsProvider(
                            URI.create("http://localhost/"), HttpClient.newHttpClient())
                    .parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> entities, String name) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadPeopleAndEntitiesWhenBlankRowsSitBetween() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(16);
        assertThat(entities.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL))
                .hasSize(11);
        assertThat(entities.stream().filter(e -> e.entityType() == EntityType.ORGANIZATION))
                .hasSize(5);
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).startsWith("ps-nt-"));
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.SANCTION));
        assertThat(entities.stream().map(SanctionedEntity::id).distinct()).hasSize(16);
    }

    @Test
    void shouldReadTheFullRecordWhenAPersonHasEveryColumn() throws Exception {
        SanctionedEntity p = sample().get(0);

        assertThat(p.primaryName().fullName()).isEqualTo("ايتي زار");
        assertThat(p.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(p.aliases()).extracting(NameInfo::fullName).containsExactly("איתי זר");
        assertThat(p.aliases().get(0).script()).isEqualTo(ScriptType.OTHER);
        assertThat(p.gender()).isEqualTo(Gender.MALE);
        assertThat(p.datesOfBirth()).containsExactly(LocalDate.of(1975, 10, 5));
        assertThat(p.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.NATIONAL_ID);
                            assertThat(id.value()).isEqualTo("37636685");
                            assertThat(id.issuingCountry()).isEqualTo("IL");
                        });
        assertThat(p.nationalities()).containsExactly("IL");
        assertThat(p.addresses()).singleElement().extracting(a -> a.fullAddress()).isNotNull();
        assertThat(p.remarks()).startsWith("Linked to: شبيبة التلال/فتيان التلال");
        assertThat(p.listedDate()).isEqualTo(Instant.parse("2025-08-19T00:00:00Z"));
    }

    @Test
    void shouldTurnNicknamesIntoAliasesWhenTheNameCellGivesThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(named(entities, "هارئيل ليبي").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("كوكو", "הראל ליבי “קוקו”");
        assertThat(named(entities, "ليفي اتسحاق فيلانت").aliases())
                .extracting(NameInfo::fullName)
                .startsWith("يعقوب");
        assertThat(named(entities, "ميخائيل بن آري").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("מיכאל בן ארי");
        assertThat(named(entities, "بوعز شفيتز").aliases()).hasSize(1);
        assertThat(named(entities, "يهودا خايم خوشن (اسم العائلة السابق: اونجر)")).isNotNull();
    }

    @Test
    void shouldReadDatesWrittenAsTextWhenTheCellIsNotADate() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(named(entities, "تسدوق هكوهن").datesOfBirth())
                .containsExactly(LocalDate.of(2000, 9, 6));
        assertThat(named(entities, "ايلياف ليبي").datesOfBirth())
                .containsExactly(LocalDate.of(1985, 3, 21));
    }

    @Test
    void shouldKeepSparseRowsWhenOnlyNameNicknameAndDocumentAreGiven() throws Exception {
        SanctionedEntity p = named(sample(), "محمد أنور علي الدجني");

        assertThat(p.aliases()).extracting(NameInfo::fullName).containsExactly("راشد الدجني");
        assertThat(p.datesOfBirth()).isEmpty();
        assertThat(p.gender()).isNull();
        assertThat(p.nationalities()).isEmpty();
        assertThat(p.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.value()).isEqualTo("802484428");
                            assertThat(id.issuingCountry()).isNull();
                        });
    }

    @Test
    void shouldReadEnglishAndHebrewSpellingsWhenAnEntityHasBoth() throws Exception {
        List<SanctionedEntity> entities = sample();

        SanctionedEntity tzav = named(entities, "تساف 9");
        assertThat(tzav.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(tzav.aliases()).extracting(NameInfo::fullName).containsExactly("Tzav 9", "צו 9");
        assertThat(tzav.aliases().get(0).script()).isEqualTo(ScriptType.LATIN);
        assertThat(tzav.remarks()).isEqualTo("كيان ارهابي اسرائيلي");
        assertThat(tzav.listedDate()).isEqualTo(Instant.parse("2024-12-29T00:00:00Z"));

        SanctionedEntity price = named(entities, "تدفيع الثمن (تاغ ميخير)");
        assertThat(price.remarks()).endsWith("Last amendment: لفظ (كيان) بدلاً من (منظمة)");
        assertThat(named(entities, "شبيبة التلال / فتيان التلال").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("נוער הגבעות");
    }

    @Test
    void shouldFailWhenTheBodyIsNotAWorkbook() {
        assertThatThrownBy(
                        () ->
                                new PsTerroristsProvider(
                                                URI.create("http://localhost/"),
                                                HttpClient.newHttpClient())
                                        .parseResponse("<html></html>".getBytes()))
                .isInstanceOf(ListIngestionException.class);
    }
}
