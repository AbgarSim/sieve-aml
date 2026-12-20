package dev.sieve.ingest.hklegco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class HkLegcoProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                HkLegcoProviderTest.class.getResourceAsStream("/hk_legco_sample.json")) {
            return HkLegcoProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldReadEveryMemberWhenTheListIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .startsWith("hk-legco-13", "hk-legco-14", "hk-legco-16");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("HK");
                        });
    }

    @Test
    void shouldSplitTitleAndNamesWhenTheSalutationHasThem() throws Exception {
        SanctionedEntity president = sample().get(0);

        assertThat(president.primaryName().fullName()).isEqualTo("Starry LEE Wai-king");
        assertThat(president.primaryName().familyName()).isEqualTo("LEE");
        assertThat(president.primaryName().givenName()).isEqualTo("Starry Wai-king");
        assertThat(president.primaryName().title()).isEqualTo("Dr Hon");
        assertThat(president.remarks())
                .isEqualTo(
                        "President of the Legislative Council of Hong Kong; constituency: Kowloon"
                                + " Central (Geographical Constituency); honours: GBS, JP");
    }

    @Test
    void shouldAddChineseNamesWhenTheSearchKeyHasThem() throws Exception {
        SanctionedEntity member = sample().get(1);

        assertThat(member.aliases()).extracting(NameInfo::fullName).containsExactly("陳克勤", "陈克勤");
        assertThat(member.aliases()).allMatch(a -> a.script() == ScriptType.CJK);
        assertThat(sample().get(0).aliases()).extracting(NameInfo::fullName).containsExactly("李慧琼");
    }

    @Test
    void shouldLeaveOutHonoursWhenTheyAreADash() throws Exception {
        SanctionedEntity member = sample().get(4);

        assertThat(member.primaryName().fullName()).isEqualTo("David LAM Tzit-yuen");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the Legislative Council of Hong Kong; constituency: Medical and"
                                + " Health Services (Functional Constituency)");
        assertThat(sample().get(2).remarks()).contains("constituency: Election Committee;");
        assertThat(sample().get(5).primaryName().title()).isEqualTo("Revd Canon Hon");
    }

    @Test
    void shouldFailWhenTheListIsEmpty() {
        assertThatThrownBy(() -> HkLegcoProvider.parse(MAPPER.readTree("{\"data\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
