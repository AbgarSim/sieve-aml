package dev.sieve.ingest.ethopr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class EtHoprProviderTest {

    private static String page() throws IOException {
        try (InputStream in =
                EtHoprProviderTest.class.getResourceAsStream("/et_hopr_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return EtHoprProvider.parse(List.of(page()));
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "et-hopr-7",
                        "et-hopr-8",
                        "et-hopr-9",
                        "et-hopr-10",
                        "et-hopr-11",
                        "et-hopr-12");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("ET"));
    }

    @Test
    void shouldRemoveHonorificAndReadTitleWhenAMemberIsListed() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("ኤፍሬም ተሰማ ታሬሳ");
        assertThat(m.primaryName().givenName()).isEqualTo("ኤፍሬም");
        assertThat(m.primaryName().title()).isEqualTo("አቶ");
        assertThat(m.primaryName().script()).isEqualTo(ScriptType.OTHER);
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Peoples' Representatives of Ethiopia; party: ብልጽግና"
                                + " ፓርቲ; region: ኦሮሚያ; constituency: ጉሊሶ አይራ ቦጂ ጮቆርሣ");
        assertThat(m.images().get(0).url()).startsWith("https://www.hopr.gov.et/admin/Files/");
        assertThat(m.images().get(0).url()).doesNotContain(" ");
    }

    @Test
    void shouldSetFemaleGenderWhenTheTitleIsMrs() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("ነቢያት ጥላሁን ጫሚሶ");
        assertThat(entities.get(0).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(3).remarks()).contains("party: የአማራ ብሔራዊ ንቅናቄ");
    }

    @Test
    void shouldReadTheLastPageWhenTheListIsPaged() throws IOException {
        assertThat(EtHoprProvider.lastPage(page())).isEqualTo(390);
    }

    @Test
    void shouldFailWhenThePagesHaveNoMembers() {
        assertThatThrownBy(() -> EtHoprProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
