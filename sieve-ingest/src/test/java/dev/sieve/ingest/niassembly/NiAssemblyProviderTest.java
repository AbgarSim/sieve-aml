package dev.sieve.ingest.niassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class NiAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                NiAssemblyProviderTest.class.getResourceAsStream("/ni_assembly_members.json")) {
            return NiAssemblyProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void readsEveryMemberOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("ni-mla-5797", "ni-mla-5307", "ni-mla-5800");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Caoimhe Archibald");
        assertThat(m.primaryName().givenName()).isEqualTo("Caoimhe");
        assertThat(m.primaryName().familyName()).isEqualTo("Archibald");
        assertThat(m.nationalities()).containsExactly("GB");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Legislative Assembly for East Londonderry (Northern"
                                + " Ireland); party: Sinn Féin");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                NiAssemblyProvider.parse(
                                        new ObjectMapper()
                                                .readTree("{\"AllMembersList\":{\"Member\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
