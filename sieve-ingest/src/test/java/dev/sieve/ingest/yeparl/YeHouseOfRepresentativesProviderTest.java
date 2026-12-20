package dev.sieve.ingest.yeparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class YeHouseOfRepresentativesProviderTest {

    private static JsonNode page() throws IOException {
        try (InputStream in =
                YeHouseOfRepresentativesProviderTest.class.getResourceAsStream(
                        "/ye_house_representatives_sample.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        JsonNode page = page();
        return YeHouseOfRepresentativesProvider.parse(List.of(page, page));
    }

    private static SanctionedEntity byId(String id) throws IOException {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldReadEachMemberPostOnceWhenPagesRepeatPosts() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(7);
        assertThat(entities.get(0).id()).isEqualTo("ye-mp-2817");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.YE_HOUSE_OF_REPRESENTATIVES);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("YE");
                        });
    }

    @Test
    void shouldSkipPostsWithoutAMemberTableWhenTheCategoryHoldsNews() throws IOException {
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotContain("ye-mp-4443");
    }

    @Test
    void shouldMapTheMemberTableWhenParsingAPost() throws IOException {
        SanctionedEntity m = byId("ye-mp-2817");

        assertThat(m.primaryName().fullName()).isEqualTo("سنان عبدالولي العجي");
        assertThat(m.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(m.aliases()).isEmpty();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of Yemen; constituency: 301;"
                                + " governorate: الضالع; political bloc: المؤتمر الشعبي العام;"
                                + " committee: الشؤون الدستورية والقانونية (مقررا)");
        assertThat(m.images()).hasSize(1);
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://parliament-ye.com/wp-content/uploads/2023/02/1606874220.301.jpg");
        assertThat(m.images().get(0).pageUrl())
                .isEqualTo("https://parliament-ye.com/index.php/2817/");
    }

    @Test
    void shouldKeepTheShorterTitleAsAnAliasWhenItDiffersFromTheTable() throws IOException {
        SanctionedEntity m = byId("ye-mp-2771");

        assertThat(m.primaryName().fullName()).isEqualTo("أحمد أحمد محسن العقاري");
        assertThat(m.aliases()).extracting(NameInfo::fullName).containsExactly("أحمد أحمد العقاري");
    }

    @Test
    void shouldDropTatweelWhenTheNameIsStretched() throws IOException {
        SanctionedEntity m = byId("ye-mp-2519");

        assertThat(m.primaryName().fullName()).isEqualTo("اسماعيل عبدالرحمن السماوي");
        assertThat(m.aliases()).isEmpty();
    }

    @Test
    void shouldFailWhenNoPostHasAMemberTable() {
        assertThatThrownBy(
                        () ->
                                YeHouseOfRepresentativesProvider.parse(
                                        List.of(new ObjectMapper().readTree("[]"))))
                .isInstanceOf(ListIngestionException.class);
    }
}
