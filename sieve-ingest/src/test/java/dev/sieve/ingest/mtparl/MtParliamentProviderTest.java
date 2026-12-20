package dev.sieve.ingest.mtparl;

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

class MtParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                MtParliamentProviderTest.class.getResourceAsStream("/mt_parlament_sample.html")) {
            return MtParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberOnceWhenThePageRepeatsThemInComments() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "mt-mp-abela-fleur",
                        "mt-mp-abela-jo-etienne",
                        "mt-mp-abela-robert",
                        "mt-mp-agius-decelis-anthony",
                        "mt-mp-cachia-naomi",
                        "mt-mp-abela-chetcuti-janice",
                        "mt-mp-borg-alex",
                        "mt-mp-tabone-frank-anthony");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldSplitNameAndGroupWhenTheMemberIsListed() throws IOException {
        SanctionedEntity mp = sample().get(3);

        assertThat(mp.primaryName().fullName()).isEqualTo("Anthony Agius Decelis");
        assertThat(mp.primaryName().familyName()).isEqualTo("Agius Decelis");
        assertThat(mp.primaryName().givenName()).isEqualTo("Anthony");
        assertThat(mp.nationalities()).containsExactly("MT");
        assertThat(mp.remarks())
                .isEqualTo("Member of the Parliament of Malta; group: Labour Party");
    }

    @Test
    void shouldKeepTheOfficeWhenTheNameIsFollowedByOne() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).primaryName().fullName()).isEqualTo("Robert Abela");
        assertThat(entities.get(2).remarks())
                .isEqualTo(
                        "Member of the Parliament of Malta; Prime Minister; group: Labour Party");
        assertThat(entities.get(6).remarks())
                .isEqualTo(
                        "Member of the Parliament of Malta; Opposition Leader; group: Nationalist"
                                + " Party");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(
                        () ->
                                MtParliamentProvider.parse(
                                        "<html><!-- <a href=\"/en/15th-leg/political-groups/x/y/\">Y, X</a> --></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
