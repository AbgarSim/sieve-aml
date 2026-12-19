package dev.sieve.ingest.vnassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class VnNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                VnNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/vn_national_assembly_sample.html")) {
            return VnNationalAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static SanctionedEntity byId(String id) throws IOException {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldReadEachDeputyOnceWhenTheyAppearInSeveralMenus() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "vn-na-4865",
                        "vn-na-5261",
                        "vn-na-5125",
                        "vn-na-2284",
                        "vn-na-2205",
                        "vn-na-2238",
                        "vn-na-2271",
                        "vn-na-2334");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.VN_NATIONAL_ASSEMBLY);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("VN");
                        });
    }

    @Test
    void shouldSplitTheNameAtTheNonBreakingSpaceWhenMappingADeputy() throws IOException {
        SanctionedEntity d = byId("vn-na-4865");

        assertThat(d.primaryName().fullName()).isEqualTo("Đoàn Thị Lê An");
        assertThat(d.primaryName().givenName()).isEqualTo("An");
        assertThat(d.primaryName().familyName()).isEqualTo("Đoàn");
        assertThat(d.remarks())
                .isEqualTo("Deputy of the 15th National Assembly of Vietnam (2021-2026)");
    }

    @Test
    void shouldAddRolesWhenTheDeputyIsFullTimeOrOnTheStandingCommittee() throws IOException {
        assertThat(byId("vn-na-2271").remarks())
                .isEqualTo(
                        "Deputy of the 15th National Assembly of Vietnam (2021-2026); member of"
                                + " the Standing Committee of the National Assembly; full-time"
                                + " deputy");
        assertThat(byId("vn-na-5125").remarks()).endsWith("(2021-2026); full-time deputy");
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(() -> VnNationalAssemblyProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
