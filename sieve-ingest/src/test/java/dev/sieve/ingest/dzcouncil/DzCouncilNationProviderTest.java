package dev.sieve.ingest.dzcouncil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class DzCouncilNationProviderTest {

    private static String page(String name) throws Exception {
        try (InputStream in = DzCouncilNationProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return DzCouncilNationProvider.parse(
                List.of(
                        page("/dz_council_nation_page1.html"),
                        page("/dz_council_nation_page11.html")));
    }

    @Test
    void shouldReadEveryCardWhenTheListIsPaged() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "dz-cn-6a2923b147936",
                        "dz-cn-68ed0393cbe94",
                        "dz-cn-6835eba490694",
                        "dz-cn-670e2d965abc6",
                        "dz-cn-670e2d6dd0ed1");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("DZ"));
    }

    @Test
    void shouldSplitFamilyAndGivenNamesWhenTwoSpacesSeparateThem() throws Exception {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("قطيط محمد الهادي");
        assertThat(m.primaryName().familyName()).isEqualTo("قطيط");
        assertThat(m.primaryName().givenName()).isEqualTo("محمد الهادي");
        assertThat(m.primaryName().script()).isEqualTo(ScriptType.ARABIC);
        assertThat(m.remarks())
                .isEqualTo("Member of the Council of the Nation of Algeria; group: جبهة المستقبل");
        assertThat(sample().get(4).primaryName().familyName()).isEqualTo("وجدي دمرجي");
    }

    @Test
    void shouldKeepCurrentOfficesOnlyWhenACardMarksOneAsEnded() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).remarks())
                .isEqualTo("Member of the Council of the Nation of Algeria; group: الثلث الرئاسي");
        assertThat(entities.get(4).remarks())
                .isEqualTo(
                        "Member of the Council of the Nation of Algeria; office: مقرر لجنة; group:"
                                + " الثلث الرئاسي");
    }

    @Test
    void shouldFailWhenNoPageHasMembers() {
        assertThatThrownBy(() -> DzCouncilNationProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
