package dev.sieve.ingest.hkpo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class HkPrincipalOfficialsProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                HkPrincipalOfficialsProviderTest.class.getResourceAsStream(
                        "/hk_principal_officials_sample.html")) {
            return HkPrincipalOfficialsProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryListedOfficialWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(11);
        assertThat(entities.get(0).id()).isEqualTo("hk-po-cs");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.HK_PRINCIPAL_OFFICIALS);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("HK");
                        });
    }

    @Test
    void shouldSplitOfficeTitleAndHonoursWhenMappingAnOfficial() throws IOException {
        SanctionedEntity cs = sample().get(0);

        assertThat(cs.primaryName().fullName()).isEqualTo("Chan Kwok-ki");
        assertThat(cs.gender()).isEqualTo(Gender.MALE);
        assertThat(cs.remarks())
                .isEqualTo(
                        "Chief Secretary for Administration (Hong Kong SAR); Secretaries of"
                                + " Departments");
    }

    @Test
    void shouldKeepCommasInTheOfficeWhenTheOfficeHasThem() throws IOException {
        SanctionedEntity icac =
                sample().stream()
                        .filter(e -> e.id().equals("hk-po-cicac"))
                        .findFirst()
                        .orElseThrow();

        assertThat(icac.primaryName().fullName()).isEqualTo("Woo Ying-ming");
        assertThat(icac.remarks())
                .startsWith("Commissioner, Independent Commission Against Corruption (Hong Kong");
    }

    @Test
    void shouldSetGenderOnlyWhenTheTitleGivesIt() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .filteredOn(e -> e.id().equals("hk-po-sdev") || e.id().equals("hk-po-shya"))
                .extracting(SanctionedEntity::gender)
                .containsOnly(Gender.FEMALE);
        SanctionedEntity health =
                entities.stream()
                        .filter(e -> e.id().equals("hk-po-shealth"))
                        .findFirst()
                        .orElseThrow();
        assertThat(health.primaryName().fullName()).isEqualTo("Chung-mau Lo");
        assertThat(health.gender()).isNotEqualTo(Gender.MALE).isNotEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldIgnoreCommentedOutEntriesWhenThePageHidesThem() throws IOException {
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotContain("hk-po-shouse");
    }

    @Test
    void shouldFailWhenThePageHasNoOfficials() {
        assertThatThrownBy(() -> HkPrincipalOfficialsProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
