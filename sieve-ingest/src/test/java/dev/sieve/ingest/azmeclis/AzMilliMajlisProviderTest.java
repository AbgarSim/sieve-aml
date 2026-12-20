package dev.sieve.ingest.azmeclis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AzMilliMajlisProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                AzMilliMajlisProviderTest.class.getResourceAsStream("/az_parliament_sample.html")) {
            return AzMilliMajlisProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "az-mp-859",
                        "az-mp-837",
                        "az-mp-908",
                        "az-mp-806",
                        "az-mp-831",
                        "az-mp-813",
                        "az-mp-871");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AZ"));
    }

    @Test
    void shouldSplitNameAndReadDistrictWhenADeputyIsListed() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("ABBASOV Aqil Məhəmməd oğlu");
        assertThat(m.primaryName().familyName()).isEqualTo("ABBASOV");
        assertThat(m.primaryName().givenName()).isEqualTo("Aqil");
        assertThat(m.primaryName().middleName()).isEqualTo("Məhəmməd oğlu");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Deputy of the Milli Məclis (Azerbaijan); district: 85 saylı Füzuli -"
                                + " Ağcabədi seçki dairəsi");
        assertThat(m.images()).hasSize(1);
        assertThat(m.images().get(0).url())
                .isEqualTo("https://meclis.gov.az//photos/MM/7/Aqil_Abbas.jpg");
    }

    @Test
    void shouldReadGenderFromThePatronymicWhenItIsGiven() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).primaryName().middleName()).isEqualTo("Xaimoviç");
        assertThat(entities.get(4).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldLeaveGenderUnsetWhenThereIsNoPatronymic() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().familyName()).isEqualTo("BÜLBÜLOĞLU");
        assertThat(m.primaryName().givenName()).isEqualTo("Polad");
        assertThat(m.primaryName().middleName()).isNull();
        assertThat(m.gender()).isNull();
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(() -> AzMilliMajlisProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
