package dev.sieve.ingest.eeriigikogu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class EeRiigikoguProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                EeRiigikoguProviderTest.class.getResourceAsStream("/ee_riigikogu_sample.json")) {
            return EeRiigikoguProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ee-mp-6b45cfb5-8a17-481c-b674-80fc00c6cf5d",
                        "ee-mp-64c0141f-371b-4520-8a50-09e65231f775",
                        "ee-mp-7655e8d3-b658-49f0-8e09-f6cbc4a2c714");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Lauri Hussar");
        assertThat(m.primaryName().familyName()).isEqualTo("Hussar");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1973, 9, 4));
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("EE");
        assertThat(m.remarks())
                .isEqualTo(
                        "President of the Riigikogu (Estonia); faction: Estonia 200 Parliamentary"
                                + " Group; since 2023-04-10");
    }

    @Test
    void readsGender() throws IOException {
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void failsOnAnEmptyAnswer() throws IOException {
        assertThatThrownBy(() -> EeRiigikoguProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
