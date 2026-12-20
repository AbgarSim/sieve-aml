package dev.sieve.ingest.sosenate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class SoSenateProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                SoSenateProviderTest.class.getResourceAsStream("/so_senate_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadLeadershipThenSenatorsButNotFormerSenatorsWhenParsingThePage() throws Exception {
        List<SanctionedEntity> entities = SoSenateProvider.parse(sample());

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Cabdi Xaashi Cabdullaahi",
                        "Samsam Ibraahim Cali",
                        "Ilyaas Badal Gaboose",
                        "Siciid Siyaad Shirwac",
                        "Duniya Maxamed Cali",
                        "Nuur Maxamed Geedi Canjeex",
                        "Maxamed Cismaan Majino",
                        "Cabdiweli Ibraahim Aadan");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("so-sen-[0-9a-f]{12}");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("SO");
                        });
    }

    @Test
    void shouldKeepTheOfficeWhenReadingALeadershipCard() throws Exception {
        SanctionedEntity chair = SoSenateProvider.parse(sample()).get(0);

        assertThat(chair.remarks())
                .isEqualTo(
                        "Member of the Upper House of the Federal Parliament of Somalia for"
                                + " Somaliland; Guddoomiyaha Golaha");
        assertThat(chair.datesOfBirth()).containsExactly(LocalDate.of(1946, 1, 25));
        assertThat(chair.images()).isEmpty();
    }

    @Test
    void shouldMapStatePhotoAndBirthDateWhenReadingTheSenatorArray() throws Exception {
        SanctionedEntity m = SoSenateProvider.parse(sample()).get(2);

        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Upper House of the Federal Parliament of Somalia for Jubaland");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1963, 10, 23));
        assertThat(m.images().get(0).url())
                .isEqualTo("https://senate.gov.so/wp-content/uploads/2026/08/sen.-gabboose.png");
    }

    @Test
    void shouldKeepTheNicknameAsAnAliasWhenTheNameEndsWithOne() throws Exception {
        SanctionedEntity m = SoSenateProvider.parse(sample()).get(7);

        assertThat(m.aliases()).hasSize(1);
        assertThat(m.aliases().get(0).fullName()).isEqualTo("Garyare");
        assertThat(m.aliases().get(0).nameType()).isEqualTo(NameType.AKA);
        assertThat(m.datesOfBirth()).isEmpty();
    }

    @Test
    void shouldReadOnlyUnambiguousDatesWhenTheyUseSlashes() {
        assertThat(SoSenateProvider.birthDate("27/01/1970")).isEqualTo(LocalDate.of(1970, 1, 27));
        assertThat(SoSenateProvider.birthDate("5/15/1951")).isEqualTo(LocalDate.of(1951, 5, 15));
        assertThat(SoSenateProvider.birthDate("1/1/1962")).isEqualTo(LocalDate.of(1962, 1, 1));
        assertThat(SoSenateProvider.birthDate("1/10/1963")).isNull();
        assertThat(SoSenateProvider.birthDate("1954")).isNull();
        assertThat(SoSenateProvider.birthDate("")).isNull();
    }

    @Test
    void shouldSetCapitalisedStatesInTheUsualCaseWhenReadingTheRegion() {
        assertThat(SoSenateProvider.region("SOMALILAND")).isEqualTo("Somaliland");
        assertThat(SoSenateProvider.region("Koonfur Galbeed")).isEqualTo("Koonfur Galbeed");
        assertThat(SoSenateProvider.region("")).isNull();
    }

    @Test
    void shouldFailWhenThePageListsNoSenators() {
        assertThatThrownBy(() -> SoSenateProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldUnpackThePageWhenTheServerSendsItGzipped() throws Exception {
        byte[] plain = sample().getBytes(StandardCharsets.UTF_8);
        var out = new ByteArrayOutputStream();
        try (var gz = new GZIPOutputStream(out)) {
            gz.write(plain);
        }

        assertThat(SoSenateProvider.gunzipIfNeeded(out.toByteArray())).isEqualTo(plain);
        assertThat(SoSenateProvider.gunzipIfNeeded(plain)).isSameAs(plain);
    }
}
