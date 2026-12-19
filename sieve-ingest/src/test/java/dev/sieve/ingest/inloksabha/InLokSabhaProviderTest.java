package dev.sieve.ingest.inloksabha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class InLokSabhaProviderTest {

    private static final InLokSabhaProvider PROVIDER =
            new InLokSabhaProvider(
                    URI.create("http://localhost/member"), HttpClient.newHttpClient());

    // Eight members of the real endpoint answer (read 2026-12-19), with the contact fields left
    // out: three sitting, two former members of the 17th Lok Sabha, one of the 10th and two who
    // resigned in the 16th.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                InLokSabhaProviderTest.class.getResourceAsStream("/in_lok_sabha_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldKeepSittingAndRecentMembers() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "in-ls-5814", "in-ls-344", "in-ls-5677", "in-ls-5175", "in-ls-2654");
    }

    @Test
    void shouldMapSittingMember() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.listSource()).isEqualTo(ListSource.IN_LOK_SABHA);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Raja A");
        assertThat(e.primaryName().title()).isEqualTo("Shri");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1963, 5, 10));
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.nationalities()).containsExactly("IN");
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the 18th Lok Sabha (India); party: Dravida Munnetra Kazhagam"
                                + " (DMK); constituency: Nilgiris, Tamil Nadu; Lok Sabhas: 11, 13,"
                                + " 14, 15, 17, 18");
        assertThat(e.images()).hasSize(1);
        assertThat(e.topics()).containsExactly(RiskTopic.PEP);
    }

    @Test
    void shouldMarkFormerMember() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.primaryName().fullName()).isEqualTo("Farooq Abdullah");
        assertThat(e.remarks())
                .startsWith("Former member of the Lok Sabha (India), last in the 17th Lok Sabha;");
    }

    @Test
    void shouldFailWithoutSittingMembers() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"membersDtoList\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
