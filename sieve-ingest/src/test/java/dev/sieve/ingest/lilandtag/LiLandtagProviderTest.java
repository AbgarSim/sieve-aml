package dev.sieve.ingest.lilandtag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LiLandtagProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                LiLandtagProviderTest.class.getResourceAsStream("/li_landtag_sample.html")) {
            return LiLandtagProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static SanctionedEntity byId(String id) throws IOException {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldReadEachMemberOnceWhenTheLeadersAreListedTwice() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(14);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .startsWith("li-lt-130", "li-lt-2668", "li-lt-2664")
                .doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.LI_LANDTAG);
                            assertThat(e.nationalities()).containsExactly("LI");
                        });
    }

    @Test
    void shouldKeepDistrictOfficeAndPartyWhenReadingThePresident() throws IOException {
        SanctionedEntity s = byId("li-lt-130");

        assertThat(s.primaryName().fullName()).isEqualTo("Manfred Kaufmann");
        assertThat(s.primaryName().familyName()).isEqualTo("Kaufmann");
        assertThat(s.primaryName().givenName()).isEqualTo("Manfred");
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Landtag of Liechtenstein for Oberland; Präsident; party: VU");
        assertThat(s.gender()).isEqualTo(Gender.MALE);
        assertThat(s.images().get(0).url())
                .isEqualTo(
                        "https://www.landtag.li//files/attachments//thumbnails/resize/235x235/"
                                + "VU-Kaufmann-Manfred.png");
    }

    @Test
    void shouldSplitDoubleBarrelledFamilyNamesWhenTheCaptionGivesTheOrder() throws IOException {
        SanctionedEntity s = byId("li-lt-2664");

        assertThat(s.primaryName().fullName()).isEqualTo("Dagmar Bühler-Nigsch");
        assertThat(s.primaryName().familyName()).isEqualTo("Bühler-Nigsch");
        assertThat(s.gender()).isEqualTo(Gender.FEMALE);
        assertThat(s.remarks())
                .isEqualTo("Member of the Landtag of Liechtenstein for Oberland; party: VU");
    }

    @Test
    void shouldMarkDeputiesWhenListedUnderTheDeputyHeading() throws IOException {
        SanctionedEntity s = byId("li-lt-2858");

        assertThat(s.primaryName().fullName()).isEqualTo("Brigit Elkuch");
        assertThat(s.remarks())
                .startsWith("Deputy member of the Landtag of Liechtenstein for Unterland");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> LiLandtagProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
