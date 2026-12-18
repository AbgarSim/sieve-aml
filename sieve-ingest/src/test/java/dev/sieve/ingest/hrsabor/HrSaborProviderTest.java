package dev.sieve.ingest.hrsabor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class HrSaborProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                HrSaborProviderTest.class.getResourceAsStream("/hr_sabor_members.html")) {
            String page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return HrSaborProvider.parse(List.of(page, page));
        }
    }

    @Test
    void readsEveryMemberOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("hr-mp-ackar-kresimir-11-term", "hr-mp-baradic-nikolina-11-term");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Krešimir Ačkar");
        assertThat(m.primaryName().familyName()).isEqualTo("Ačkar");
        assertThat(m.primaryName().givenName()).isEqualTo("Krešimir");
        assertThat(m.nationalities()).containsExactly("HR");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Croatian Parliament (11th term of the Croatian Parliament"
                                + " (16 May 2024)) for the 1st constituency; party: HDZ; mandate:"
                                + " Active");
    }

    @Test
    void failsOnPagesWithoutMembers() {
        assertThatThrownBy(() -> HrSaborProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
