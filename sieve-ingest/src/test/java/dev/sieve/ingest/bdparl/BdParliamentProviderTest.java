package dev.sieve.ingest.bdparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BdParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BdParliamentProviderTest.class.getResourceAsStream("/bd_parliament_sample.html")) {
            return BdParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldKeyMembersBySeatNumberWhenTheSerialNumberDiffers() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "bd-mp-1", "bd-mp-10", "bd-mp-26", "bd-mp-248", "bd-mp-301", "bd-mp-350");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("BD");
                        });
    }

    @Test
    void shouldSplitOffTheTitleAndNameTheConstituencyWhenTheSeatIsElected() throws Exception {
        SanctionedEntity member = sample().get(0);

        assertThat(member.primaryName().fullName()).isEqualTo("Muhammad Nawshad Zamir");
        assertThat(member.primaryName().title()).isEqualTo("Barrister");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the Parliament of Bangladesh for Panchagarh-1 (seat 1);"
                                + " Bangladesh Nationalist Party (BNP)");
    }

    @Test
    void shouldDecodeThePartyAndNameTheReservedSeatWhenTheMemberSitsForWomen() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).remarks()).endsWith("; People's Solidarity Movement");
        assertThat(entities.get(4).remarks())
                .isEqualTo(
                        "Member of the Parliament of Bangladesh, seat 301 reserved for women"
                                + " (Women Seat-1); Bangladesh Nationalist Party (BNP)");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> BdParliamentProvider.parse("<table></table>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
