package dev.sieve.ingest.snassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SnNationalAssemblyProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                SnNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/sn_assembly_sample.json")) {
            return SnNationalAssemblyProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenThePayloadIsFlattened() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sn-an-2319",
                        "sn-an-2317",
                        "sn-an-393",
                        "sn-an-318",
                        "sn-an-14",
                        "sn-an-1215",
                        "sn-an-6349");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.SN_NATIONAL_ASSEMBLY);
                            assertThat(e.nationalities()).containsExactly("SN");
                            assertThat(e.images()).isEmpty();
                        });
    }

    @Test
    void shouldKeepListConstituencyAndGroupWhenTheDeputyHasASeat() throws IOException {
        SanctionedEntity d = sample().get(2);

        assertThat(d.primaryName().fullName()).isEqualTo("AMADOU BA");
        assertThat(d.primaryName().givenName()).isEqualTo("AMADOU");
        assertThat(d.primaryName().familyName()).isEqualTo("BA");
        assertThat(d.gender()).isEqualTo(Gender.MALE);
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1976, 12, 4));
        assertThat(d.placesOfBirth()).containsExactly("ROSSO R I M");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Senegal; elected on the list: Pastef"
                                + " THIES titulaire; constituency: THIES; party or coalition:"
                                + " PASTEF; parliamentary group: PASTEF");
    }

    @Test
    void shouldLeaveOutTheConstituencyWhenTheSeatIsNational() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Senegal; elected on the list: DIAM AK"
                                + " NJARIN nationale titulaire; party or coalition: DIAM AK"
                                + " NJARIN; parliamentary group: Non inscrits");
        assertThat(entities.get(4).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(6).datesOfBirth()).isEmpty();
    }

    @Test
    void shouldFailWhenThePayloadHasNoDeputies() throws IOException {
        assertThatThrownBy(
                        () ->
                                SnNationalAssemblyProvider.parse(
                                        MAPPER.readTree(
                                                "[{\"data\":1},[\"ShallowReactive\",2],{}]")))
                .isInstanceOf(ListIngestionException.class);
        assertThatThrownBy(() -> SnNationalAssemblyProvider.parse(MAPPER.readTree("{}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
