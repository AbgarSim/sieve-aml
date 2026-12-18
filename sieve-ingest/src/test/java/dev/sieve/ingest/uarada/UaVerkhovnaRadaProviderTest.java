package dev.sieve.ingest.uarada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UaVerkhovnaRadaProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static JsonNode sampleJson() throws IOException {
        try (InputStream in =
                UaVerkhovnaRadaProviderTest.class.getResourceAsStream("/ua_rada_mps_sample.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    @Test
    void keepsSittingAndRecentlyDepartedDeputies() throws IOException {
        List<SanctionedEntity> entities = UaVerkhovnaRadaProvider.parse(sampleJson(), TODAY);

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("ua-mp-21253", "ua-mp-21039", "ua-mp-20990", "ua-mp-21220");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws IOException {
        SanctionedEntity d = UaVerkhovnaRadaProvider.parse(sampleJson(), TODAY).get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Пашковський Максим Ігорович");
        assertThat(d.primaryName().familyName()).isEqualTo("Пашковський");
        assertThat(d.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Максим Ігорович Пашковський");
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1983, 3, 24));
        assertThat(d.nationalities()).containsExactly("UA");
        assertThat(d.gender()).isEqualTo(Gender.MALE);
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Verkhovna Rada of Ukraine (9th convocation); Виборчий"
                                + " округ № 11, Вінницька область; party: Безпартійний; since"
                                + " 2019-08-29");
    }

    @Test
    void notesTheEndOfAMandate() throws IOException {
        SanctionedEntity d = UaVerkhovnaRadaProvider.parse(sampleJson(), TODAY).get(3);

        assertThat(d.gender()).isEqualTo(Gender.FEMALE);
        assertThat(d.remarks()).endsWith("; since 2019-08-29; until 2026-11-13");
    }

    @Test
    void failsOnAnEmptyFile() throws IOException {
        assertThatThrownBy(
                        () ->
                                UaVerkhovnaRadaProvider.parse(
                                        new ObjectMapper().readTree("[]"), TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
