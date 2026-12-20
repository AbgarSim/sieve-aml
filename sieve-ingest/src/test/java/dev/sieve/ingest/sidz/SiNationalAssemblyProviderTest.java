package dev.sieve.ingest.sidz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SiNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                SiNationalAssemblyProviderTest.class.getResourceAsStream("/si_dz_sample.xml")) {
            return SiNationalAssemblyProvider.parse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryDeputyWhenTheFileIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "si-dz-P018",
                        "si-dz-P029",
                        "si-dz-P040",
                        "si-dz-P169",
                        "si-dz-P361",
                        "si-dz-P369",
                        "si-dz-P438",
                        "si-dz-P465",
                        "si-dz-P092");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldGiveBirthDateDistrictAndGroupWhenPublished() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Matjaž Han");
        assertThat(d.primaryName().givenName()).isEqualTo("Matjaž");
        assertThat(d.primaryName().familyName()).isEqualTo("Han");
        assertThat(d.gender()).isEqualTo(Gender.MALE);
        assertThat(d.nationalities()).containsExactly("SI");
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1971, 1, 17));
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Slovenia for district Laško; group:"
                                + " Social Democrats Deputy Group");
    }

    @Test
    void shouldReadTheSloveneBirthDateWhenTheEnglishOneIsMissingOrBroken() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).datesOfBirth()).containsExactly(LocalDate.of(1972, 10, 28));
        assertThat(entities.get(4).datesOfBirth()).containsExactly(LocalDate.of(1971, 10, 20));
        assertThat(entities.get(6).datesOfBirth()).containsExactly(LocalDate.of(1994, 2, 2));
        assertThat(entities.get(8).datesOfBirth()).containsExactly(LocalDate.of(1962, 9, 23));
        assertThat(entities.get(5).datesOfBirth()).isEmpty();
    }

    @Test
    void shouldKeepTitleAndUnaffiliatedGroupWhenListed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(4).primaryName().title()).isEqualTo("mag.");
        assertThat(entities.get(4).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).remarks())
                .endsWith("; group: Anže Logar’s Democrats Deputy Group");
        assertThat(entities.get(7).remarks()).endsWith("; group: Nepovezani poslanec - AŠ");
    }

    @Test
    void shouldFailWhenTheFileHasNoDeputies() {
        assertThatThrownBy(
                        () ->
                                SiNationalAssemblyProvider.parse(
                                        "<SIF><OSEBE/></SIF>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
