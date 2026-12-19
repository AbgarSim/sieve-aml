package dev.sieve.ingest.mgassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class MgNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                MgNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/mg_assembly_sample.json")) {
            return MgNationalAssemblyProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldLeaveOutDeceasedDeputiesWhenReadingTheList() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "mg-an-176",
                        "mg-an-181",
                        "mg-an-235",
                        "mg-an-300",
                        "mg-an-292",
                        "mg-an-234",
                        "mg-an-334");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("MG"));
    }

    @Test
    void shouldMapAGroupPresidentWhenTheRoleIsGiven() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName())
                .isEqualTo("Benjamina Avotraina Rajaobelina Mary Thomasson ANDRIAMOSA");
        assertThat(m.primaryName().familyName()).isEqualTo("ANDRIAMOSA");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Deputy of the National Assembly (Madagascar); district: Avaradrano"
                                + " (ANALAMANGA); party: Firaisankina; group: FIRAISANKINA"
                                + " (Président)");
        assertThat(m.images()).hasSize(1);
    }

    @Test
    void shouldMarkResignedAndNominatedDeputiesWhenTheStatusSaysSo() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(2).remarks())
                .isEqualTo(
                        "Former deputy of the National Assembly (Madagascar); district: Antsiranana"
                                + " I (DIANA); party: IRMAR");
        assertThat(entities.get(3).remarks())
                .startsWith("Deputy of the National Assembly (Madagascar); status: NOMINATED;");
    }

    @Test
    void shouldUseTheFamilyNameAloneWhenNoGivenNameIsListed() throws IOException {
        SanctionedEntity m = sample().get(4);

        assertThat(m.primaryName().fullName()).isEqualTo("RAYMOND");
        assertThat(sample().get(6).images()).isEmpty();
    }

    @Test
    void shouldFailWhenTheAnswerHasNoDeputies() {
        assertThatThrownBy(
                        () ->
                                MgNationalAssemblyProvider.parse(
                                        new ObjectMapper().readTree("{\"data\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
