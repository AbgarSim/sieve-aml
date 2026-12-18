package dev.sieve.ingest.usleg;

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
import java.util.Map;
import org.junit.jupiter.api.Test;

class UsStateLegislatorsProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                UsStateLegislatorsProviderTest.class.getResourceAsStream("/usleg/ak_sample.csv")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsEveryLegislator() throws IOException {
        List<SanctionedEntity> entities = UsStateLegislatorsProvider.parse(Map.of("ak", sample()));

        assertThat(entities).hasSize(8);
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsNameRoleBirthDateAndGender() throws IOException {
        SanctionedEntity story =
                UsStateLegislatorsProvider.parse(Map.of("ak", sample())).stream()
                        .filter(e -> e.primaryName().fullName().equals("Andi Story"))
                        .findFirst()
                        .orElseThrow();

        assertThat(story.id()).isEqualTo("us-leg-7db414a5-dd7e-48a9-aba2-9c0204f93a5c");
        assertThat(story.primaryName().familyName()).isEqualTo("Story");
        assertThat(story.remarks())
                .isEqualTo("Member of the Alaska House, district 3; party: Democratic");
        assertThat(story.datesOfBirth()).containsExactly(LocalDate.of(1959, 4, 2));
        assertThat(story.gender()).isEqualTo(Gender.FEMALE);
        assertThat(story.nationalities()).containsExactly("US");
        assertThat(story.programs().get(0).code()).isEqualTo("US-AK-LEGISLATURE");
    }

    @Test
    void namesTheSenate() throws IOException {
        SanctionedEntity stedman =
                UsStateLegislatorsProvider.parse(Map.of("ak", sample())).stream()
                        .filter(e -> e.primaryName().fullName().equals("Bert Stedman"))
                        .findFirst()
                        .orElseThrow();

        assertThat(stedman.remarks()).startsWith("Member of the Alaska Senate, district A");
        assertThat(stedman.gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void coversEveryState() {
        assertThat(UsStateLegislatorsProvider.STATES).hasSize(52).containsKeys("dc", "pr", "wy");
    }

    @Test
    void failsWhenTheColumnsChange() {
        assertThatThrownBy(() -> UsStateLegislatorsProvider.parse(Map.of("ak", "a,b\n1,2\n")))
                .isInstanceOf(ListIngestionException.class);
    }
}
