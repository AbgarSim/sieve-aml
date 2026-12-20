package dev.sieve.ingest.npparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class NpParliamentProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

    private static JsonNode sampleJson() throws Exception {
        try (InputStream in =
                NpParliamentProviderTest.class.getResourceAsStream("/np_parliament_sample.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    @Test
    void shouldKeepOnlySittingMembersWhenTermsHaveEnded() throws Exception {
        List<SanctionedEntity> entities = NpParliamentProvider.parse(sampleJson(), TODAY);

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("np-hr-3705", "np-hr-3900", "np-hr-3714", "np-hr-3716");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("NP");
                        });
    }

    @Test
    void shouldNameTheSpeakerAndKeepTheNepaliNameWhenTheMemberIsSpeaker() throws Exception {
        SanctionedEntity speaker = NpParliamentProvider.parse(sampleJson(), TODAY).get(0);

        assertThat(speaker.primaryName().fullName()).isEqualTo("Dol Prasad Aryal");
        assertThat(speaker.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("डोल प्रसाद अर्याल", ScriptType.OTHER));
        assertThat(speaker.remarks())
                .isEqualTo(
                        "Speaker of the House of Representatives of Nepal, elected for"
                                + " Kathmandu-9; Rastriya Swatantra Party");
    }

    @Test
    void shouldSplitOffTheTitleWhenTheNameStartsWithDr() throws Exception {
        SanctionedEntity member = NpParliamentProvider.parse(sampleJson(), TODAY).get(2);

        assertThat(member.primaryName().fullName()).isEqualTo("Amresh Kumar Singh");
        assertThat(member.primaryName().title()).isEqualTo("Dr.");
    }

    @Test
    void shouldDescribeProportionalSeatsWhenTheElectionIsIndirect() throws Exception {
        SanctionedEntity member = NpParliamentProvider.parse(sampleJson(), TODAY).get(3);

        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of Nepal, elected by"
                                + " proportional representation (Nuwakot); Nepali Congress");
    }

    @Test
    void shouldFailWhenNoMemberIsSitting() {
        assertThatThrownBy(() -> NpParliamentProvider.parse(sampleJson(), LocalDate.of(2040, 1, 1)))
                .isInstanceOf(ListIngestionException.class);
    }
}
