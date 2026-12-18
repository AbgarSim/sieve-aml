package dev.sieve.ingest.dkft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DkFolketingProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                DkFolketingProviderTest.class.getResourceAsStream("/dk_folketing_sample.json")) {
            List<JsonNode> items = new ArrayList<>();
            new ObjectMapper().readTree(in).path("value").forEach(items::add);
            return DkFolketingProvider.parse(items);
        }
    }

    @Test
    void keepsSittingMembersAndMinistersOnly() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("dk-mp-18", "dk-mp-12", "dk-mp-38");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Alex Ahrendtsen");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1967, 2, 14));
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("DK");
        assertThat(m.remarks())
                .isEqualTo("Member of the Folketing of Denmark; party: Dansk Folkeparti");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void namesMinisters() throws IOException {
        assertThat(sample().get(1).remarks())
                .isEqualTo(
                        "Member of the Folketing of Denmark; Minister of Denmark; party:"
                                + " Socialdemokratiet");
    }

    @Test
    void failsWhenNobodySits() {
        assertThatThrownBy(() -> DkFolketingProvider.parse(List.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
