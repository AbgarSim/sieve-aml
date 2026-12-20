package dev.sieve.ingest.bosenado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoSenadoProviderTest {

    private static final BoSenadoProvider PROVIDER =
            new BoSenadoProvider(
                    URI.create("http://localhost/senadores"), HttpClient.newHttpClient());

    // Six of the 144 records of the real answer (read 2026-12-20): four active titular senators,
    // an active alternate and an inactive record of an earlier term; e-mail and photo set to null.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BoSenadoProviderTest.class.getResourceAsStream("/bo_senado_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadOnlyActiveTitularSenatorsWhenTheAnswerHoldsAlternatesAndOldRecords()
            throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly("bo-sen-78", "bo-sen-73", "bo-sen-75", "bo-sen-103");
        assertThat(sample()).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldMapTheSenatorWhenTheRecordIsComplete() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.primaryName().fullName()).isEqualTo("DIEGO ESTEBAN MATEO ÁVILA NAVAJAS");
        assertThat(e.primaryName().givenName()).isEqualTo("DIEGO ESTEBAN MATEO");
        assertThat(e.primaryName().familyName()).isEqualTo("ÁVILA NAVAJAS");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1961, 9, 21));
        assertThat(e.placesOfBirth()).containsExactly("TARIJA - CERCADO - TARIJA");
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.nationalities()).containsExactly("BO");
        assertThat(e.remarks())
                .isEqualTo(
                        "Senator, Chamber of Senators of Bolivia; party: PARTIDO DEMOCRATA"
                                + " CRISTIANO (PDC)");
    }

    @Test
    void shouldReadTheGenderWhenTheCatalogueIdIsForWomen() throws Exception {
        assertThat(sample().get(1).gender()).isEqualTo(Gender.FEMALE);
        assertThat(sample().get(3).remarks())
                .endsWith("AUTONOMÍA PARA BOLIVIA SÚMATE (APB-SÚMATE)");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoActiveSenators() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"data\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
