package dev.sieve.ingest.aunsw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuNswParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuNswParliamentProviderTest.class.getResourceAsStream(
                        "/au_nsw_parliament_sample.json")) {
            return AuNswParliamentProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldReadEveryMemberWhenTheSearchIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-nsw-mp-120",
                        "au-nsw-mp-81",
                        "au-nsw-mp-2256",
                        "au-nsw-mp-133",
                        "au-nsw-mp-67",
                        "au-nsw-mp-20",
                        "au-nsw-mp-2230");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AU"));
    }

    @Test
    void shouldKeepElectoratePartyAndMinistriesWhenTheMemberSitsInTheAssembly() throws Exception {
        SanctionedEntity member = sample().get(0);

        assertThat(member.primaryName().fullName()).isEqualTo("Jenny Aitchison");
        assertThat(member.primaryName().givenName()).isEqualTo("Jenny");
        assertThat(member.primaryName().familyName()).isEqualTo("Aitchison");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the New South Wales Legislative Assembly for Maitland; party:"
                                + " Australian Labor Party; Minister for Roads; Minister for"
                                + " Regional Transport");
        assertThat(member.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("AU-NSW-LA");
    }

    @Test
    void shouldNameTheCouncilWhenTheMemberHasNoElectorate() throws Exception {
        SanctionedEntity member = sample().get(2);

        assertThat(member.primaryName().familyName()).isEqualTo("Banasiak");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the New South Wales Legislative Council; party: Shooters, Fishers"
                                + " and Farmers Party");
        assertThat(member.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("AU-NSW-LC");
    }

    @Test
    void shouldFailWhenTheSearchHasNoResults() {
        assertThatThrownBy(
                        () ->
                                AuNswParliamentProvider.parse(
                                        MAPPER.readTree(
                                                "{\"response\":{\"resultPacket\":{\"results\":[]}}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
