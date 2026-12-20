package dev.sieve.ingest.sbparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SbParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                SbParliamentProviderTest.class.getResourceAsStream("/sb_parliament_sample.html")) {
            return SbParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryCardWhenThePageListsMembers() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("sb-mp-");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("SB");
                        });
    }

    @Test
    void shouldMapNameConstituencyAndPhotoWhenReadingACard() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Peter Shanel Agovaka");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Parliament of Solomon Islands;"
                                + " constituency: Central Guadalcanal");
        assertThat(m.deceased()).isNull();
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://parliament.gov.sb/members/themembers/img/7112025/Hon.%20Peter%20Shanel.jpg");
    }

    @Test
    void shouldMarkDeceasedWhenTheMemberDiedInOffice() throws Exception {
        SanctionedEntity m = sample().get(4);

        assertThat(m.primaryName().fullName()).isEqualTo("David Gina");
        assertThat(m.deceased()).isTrue();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Parliament of Solomon Islands; constituency:"
                                + " South New Georgia Rendova and Tetepari; Died in Office -"
                                + " 15th Oct, 2026");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> SbParliamentProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
