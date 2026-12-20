package dev.sieve.ingest.cmassembly;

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

class CmNationalAssemblyProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                CmNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/cm_national_assembly_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEachMemberOnceWhenPagesRepeat() throws Exception {
        String page = sample();
        List<SanctionedEntity> entities = CmNationalAssemblyProvider.parse(List.of(page, page));

        assertThat(entities).hasSize(8);
        assertThat(entities.get(0).id()).isEqualTo("cm-mp-2994");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("CM");
                        });
    }

    @Test
    void shouldMapPartyCommitteeAndPhotoWhenReadingACard() throws Exception {
        SanctionedEntity m = CmNationalAssemblyProvider.parse(List.of(sample())).get(1);

        assertThat(m.id()).isEqualTo("cm-mp-2993");
        assertThat(m.primaryName().fullName()).isEqualTo("ABE Michael NDRA");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Cameroon; party and region: CPDM -"
                                + " NORTH-WEST; committee on finance and the budget");
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://www.assnat.cm/images/photosDepute/legislature10/ABE-Michael-NDRA.jpg");
    }

    @Test
    void shouldDropTheTrailingFullStopWhenTheNameEndsWithOne() throws Exception {
        SanctionedEntity m = CmNationalAssemblyProvider.parse(List.of(sample())).get(3);

        assertThat(m.primaryName().fullName()).isEqualTo("ADAMU Edward LAMBE");
    }

    @Test
    void shouldFindTheLinkedOffsetsWhenThePageIsPaged() throws Exception {
        assertThat(CmNationalAssemblyProvider.starts(sample()))
                .containsExactly(15, 30, 45, 60, 75, 90, 105, 120, 135);
        assertThat(CmNationalAssemblyProvider.starts("<html></html>")).isEmpty();
    }

    @Test
    void shouldFailWhenThePagesHaveNoMembers() {
        assertThatThrownBy(() -> CmNationalAssemblyProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
