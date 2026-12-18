package dev.sieve.ingest.rosenat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoSenatProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                RoSenatProviderTest.class.getResourceAsStream("/ro_senat_senators.html")) {
            return RoSenatProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEverySenatorOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ro-sen-781af753-0e1a-4820-9926-7191e4eb16df",
                        "ro-sen-3b1c3e18-cc5d-46d4-8be7-70ca0566d41f",
                        "ro-sen-dad3c5ee-3157-410a-85ff-094a63524104");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void joinsGroupAndPartyCards() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("LAVRIC Sorin");
        assertThat(s.primaryName().familyName()).isEqualTo("LAVRIC");
        assertThat(s.primaryName().givenName()).isEqualTo("Sorin");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1967, 11, 27));
        assertThat(s.nationalities()).containsExactly("RO");
        assertThat(s.remarks())
                .isEqualTo(
                        "Senator of Romania for constituency nr.29 Neamţ; group: Grupul"
                                + " parlamentar Alianța pentru Unirea Românilor; party: Alianţa"
                                + " pentru Unirea Românilor");
    }

    @Test
    void keepsASenatorSeenOnce() throws IOException {
        SanctionedEntity s = sample().get(1);

        assertThat(s.primaryName().fullName()).isEqualTo("KOVÁCS Maté");
        assertThat(s.remarks()).doesNotContain("party:");
    }

    @Test
    void failsOnAPageWithoutSenators() {
        assertThatThrownBy(() -> RoSenatProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
