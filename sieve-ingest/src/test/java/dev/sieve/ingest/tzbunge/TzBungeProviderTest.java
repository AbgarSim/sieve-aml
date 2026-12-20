package dev.sieve.ingest.tzbunge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TzBungeProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                TzBungeProviderTest.class.getResourceAsStream("/tz_bunge_sample.html")) {
            return TzBungeProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberRowWhenTheTableIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "tz-bunge-18",
                        "tz-bunge-751",
                        "tz-bunge-842",
                        "tz-bunge-846",
                        "tz-bunge-852",
                        "tz-bunge-1068",
                        "tz-bunge-1590",
                        "tz-bunge-1676");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("TZ"));
    }

    @Test
    void shouldGiveConstituencyAndPartyWhenTheMemberHoldsASeat() throws Exception {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Daniel Baran Sillo");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Tanzania (Constituent Member) for"
                                + " Babati Vijijini; party: CCM");
    }

    @Test
    void shouldNotRepeatTheSeatKindWhenTheMemberHasNoConstituency() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("Neema Peter Majule");
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Tanzania (Special Seats); party: CCM");
        assertThat(entities.get(6).remarks())
                .isEqualTo("Member of the National Assembly of Tanzania (Attorney General)");
        assertThat(entities.get(7).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Tanzania (Member from House of"
                                + " Representatives); party: CCM");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> TzBungeProvider.parse("<table></table>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
