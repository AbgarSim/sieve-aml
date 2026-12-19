package dev.sieve.ingest.tmmejlis;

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

class TmMejlisProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                TmMejlisProviderTest.class.getResourceAsStream("/tm_mejlis_sample.html")) {
            return TmMejlisProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "tm-mejlis-135",
                        "tm-mejlis-76",
                        "tm-mejlis-77",
                        "tm-mejlis-89",
                        "tm-mejlis-153",
                        "tm-mejlis-102",
                        "tm-mejlis-158");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("TM"));
    }

    @Test
    void shouldKeepNameAndReadRegionAndDistrictWhenADeputyIsListed() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Omarow Allaýar Hydyrowiç");
        assertThat(m.primaryName().familyName()).isNull();
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Deputy of the Mejlis of Turkmenistan; region: Lebap welaýaty;"
                                + " district: 72-nji «Asuda» saýlaw okrugy");
    }

    @Test
    void shouldReadGenderFromThePatronymicWhenItIsGiven() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).primaryName().fullName())
                .isEqualTo("Akyýewa Çemen Jumamyrat gyzy");
        assertThat(entities.get(3).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(6).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(6).remarks()).contains("region: Mary welaýaty");
    }

    @Test
    void shouldLeaveGenderUnsetWhenThereIsNoPatronymic() throws IOException {
        assertThat(sample().get(1).gender()).isNull();
        assertThat(sample().get(0).gender()).isNull();
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(() -> TmMejlisProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
