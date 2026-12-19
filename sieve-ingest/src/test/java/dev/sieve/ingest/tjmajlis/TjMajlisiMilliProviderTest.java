package dev.sieve.ingest.tjmajlis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TjMajlisiMilliProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                TjMajlisiMilliProviderTest.class.getResourceAsStream(
                        "/tj_majlisi_milli_sample.html")) {
            return TjMajlisiMilliProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEachMemberOnceWhenTheChairIsShownTwice() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Рустами Эмомалӣ",
                        "Аҳмадзода Раҷаб",
                        "Мирзонабот Алишер",
                        "Давлаталӣ Саид",
                        "Иматшозода Анвар",
                        "Рустамзода Замира",
                        "Ҳикматуллозода Абдуғаффор");
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .allMatch(id -> id.matches("tj-mm-[0-9a-f]{12}"))
                .doesNotHaveDuplicates();
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("TJ"));
    }

    @Test
    void shouldAddTheOfficeWhenTheMemberIsTheChairOrADeputyChair() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo("Member of the Majlisi milli of Tajikistan; Chair of the Majlisi milli");
        assertThat(entities.get(1).remarks())
                .isEqualTo(
                        "Member of the Majlisi milli of Tajikistan; First Deputy Chair of the"
                                + " Majlisi milli");
        assertThat(entities.get(2).remarks()).endsWith("; Deputy Chair of the Majlisi milli");
        assertThat(entities.get(4).remarks())
                .isEqualTo("Member of the Majlisi milli of Tajikistan");
    }

    @Test
    void shouldSplitFamilyAndGivenNameWhenTheNameIsBrokenOverTwoLines() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.primaryName().familyName()).isEqualTo("Давлаталӣ");
        assertThat(m.primaryName().givenName()).isEqualTo("Саид");
        assertThat(m.primaryName().script()).isEqualTo(ScriptType.CYRILLIC);
        assertThat(m.images()).hasSize(1);
        assertThat(m.images().get(0).pageUrl()).isEqualTo("https://majmilli.tj/davlatali-said/");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> TjMajlisiMilliProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
