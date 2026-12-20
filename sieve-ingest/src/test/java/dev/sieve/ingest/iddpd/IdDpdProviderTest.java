package dev.sieve.ingest.iddpd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class IdDpdProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in = IdDpdProviderTest.class.getResourceAsStream("/id_dpd_sample.json")) {
            return IdDpdProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldSkipTheRecordWhenItHasNoName() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "id-dpd-16",
                        "id-dpd-493",
                        "id-dpd-477",
                        "id-dpd-482",
                        "id-dpd-640",
                        "id-dpd-738");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.ID_DPD);
                            assertThat(e.nationalities()).containsExactly("ID");
                            assertThat(e.images()).isEmpty();
                            assertThat(e.gender()).isNull();
                        });
    }

    @Test
    void shouldDropTitlesWhenTheNameCarriesThem() throws IOException {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ENI SUMARNI",
                        "A.M. Fatwa",
                        "GUSTI FARID HASAN AMAN",
                        "RAHMIJATI JAHJA",
                        "FADEL MUHAMMAD",
                        "MAIMANAH UMAR");
    }

    @Test
    void shouldListTermsNewestFirstWhenTheMemberServedSeveral() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Regional Representative Council of Indonesia; terms:"
                                + " 2024-2029 (KALIMANTAN SELATAN), 2019-2024 (KALIMANTAN SELATAN),"
                                + " 2014-2019 (KALIMANTAN SELATAN), 2009-2014 (KALIMANTAN"
                                + " SELATAN)");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1967, 9, 21));
        assertThat(m.placesOfBirth()).containsExactly("BANJARMASIN");
    }

    @Test
    void shouldReadTheDateInWesternIndonesiaTimeWhenTheUtcTimeIsLate() throws IOException {
        assertThat(sample().get(4).datesOfBirth()).containsExactly(LocalDate.of(1952, 5, 20));
        assertThat(IdDpdProvider.date("not a date")).isNull();
    }

    @Test
    void shouldFailWhenTheAnswerHasNoNamedMembers() throws IOException {
        assertThatThrownBy(() -> IdDpdProvider.parse(MAPPER.readTree("[{\"id\":1}]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
