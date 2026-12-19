package dev.sieve.ingest.tdsenat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TdSenateProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                TdSenateProviderTest.class.getResourceAsStream("/td_senate_sample.html")) {
            return TdSenateProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryRowWhenThePageHoldsTheSenatorsData() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("td-sen-");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("TD");
                            assertThat(e.remarks()).isEqualTo("Member of the Senate of Chad");
                        });
    }

    @Test
    void shouldMapNameSexBirthDateAndPlaceWhenTheRowIsComplete() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("ABAKAR BEN DOGO");
        assertThat(s.primaryName().givenName()).isEqualTo("ABAKAR");
        assertThat(s.primaryName().familyName()).isEqualTo("BEN DOGO");
        assertThat(s.gender()).isEqualTo(Gender.MALE);
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1979, 5, 15));
        assertThat(s.placesOfBirth()).containsExactly("BAGASSOLA");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
        assertThat(sample().get(2).primaryName().fullName()).isEqualTo("ACHTA SALEH DAMANE");
    }

    @Test
    void shouldDropTheDoctorTitleWhenTheNameStartsWithIt() throws Exception {
        assertThat(sample().get(4).primaryName().fullName()).isEqualTo("BEYOM MALO ADRIEN");
        assertThat(sample().get(5).primaryName().fullName()).isEqualTo("HAROUN KABADI");
    }

    @Test
    void shouldLeaveBirthDetailsEmptyWhenTheRowHasNone() throws Exception {
        SanctionedEntity s = sample().get(6);

        assertThat(s.primaryName().fullName()).isEqualTo("KHADIDJA NASSOUR HASSAN");
        assertThat(s.datesOfBirth()).isEmpty();
        assertThat(s.placesOfBirth()).isEmpty();
    }

    @Test
    void shouldFailWhenThePageHasNoSenatorsData() {
        assertThatThrownBy(() -> TdSenateProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
        assertThatThrownBy(() -> TdSenateProvider.parse("const docx_senators_raw_data = ``;"))
                .isInstanceOf(ListIngestionException.class);
    }
}
