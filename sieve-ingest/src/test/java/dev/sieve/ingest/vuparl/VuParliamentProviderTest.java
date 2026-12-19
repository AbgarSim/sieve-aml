package dev.sieve.ingest.vuparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class VuParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                VuParliamentProviderTest.class.getResourceAsStream("/vu_parliament_sample.html")) {
            return VuParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEachMemberOnceWhenTheySatInSeveralLegislatures() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(10);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "vu-mp-16",
                        "vu-mp-145",
                        "vu-mp-167",
                        "vu-mp-239",
                        "vu-mp-138",
                        "vu-mp-119",
                        "vu-mp-267",
                        "vu-mp-226",
                        "vu-mp-325",
                        "vu-mp-146");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("VU");
                        });
    }

    @Test
    void shouldListTheLegislaturesWhenTheMemberSitsInTheCurrentOne() throws Exception {
        SanctionedEntity m = sample().get(3);

        assertThat(m.primaryName().fullName()).isEqualTo("Ralph REGENVANU");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Parliament of Vanuatu; 13th Legislature (2022–2024),"
                                + " 14th Legislature (2024–Present); current member");
    }

    @Test
    void shouldMarkFormerMembersWhenTheySatOnlyInOldLegislatures() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Amos ANDENG");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Parliament of Vanuatu; 1st Legislature (1980–1983);"
                                + " former member");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> VuParliamentProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
