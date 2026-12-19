package dev.sieve.ingest.tncnrd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TnCnrdProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                TnCnrdProviderTest.class.getResourceAsStream("/tn_cnrd_sample.html")) {
            return TnCnrdProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberAndSkipTheBlankRowWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "عماد الدربالي",
                        "زكية المعروفي",
                        "يوسف البرقاوي",
                        "إبراهيم الهاني",
                        "أحمد قارة علي",
                        "أحمد قتات");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("TN");
                            assertThat(e.primaryName().script()).isEqualTo(ScriptType.ARABIC);
                        });
    }

    @Test
    void shouldHashTheNameWhenBuildingIds() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).id()).isEqualTo("tn-cnrd-354ee7f74b66");
        assertThat(entities.get(5).id()).isEqualTo("tn-cnrd-d9a38fd193b7");
    }

    @Test
    void shouldReadGovernorateAndDistrictWhenRowHasThem() throws Exception {
        assertThat(sample().get(5).remarks())
                .isEqualTo(
                        "Member of the National Council of Regions and Districts (Tunisia);"
                                + " governorate: مدنين; district: الإقليم الخامس");
    }

    @Test
    void shouldFailWhenPageHasNoMembersTable() {
        assertThatThrownBy(() -> TnCnrdProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
