package dev.sieve.ingest.qashura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class QaShuraCouncilProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                QaShuraCouncilProviderTest.class.getResourceAsStream(
                        "/qa_shura_council_sample.html")) {
            return QaShuraCouncilProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryCardWhenThePageListsMembers() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(7);
        assertThat(entities.get(0).id()).isEqualTo("qa-shura-1-he-mr-hasan-bin-abdullah-al-ganim");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("QA");
                        });
    }

    @Test
    void shouldGiveTheOfficeWhenTheMemberHoldsOne() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName())
                .isEqualTo("Hassan bin Abdullah Al-Ghanim");
        assertThat(entities.get(0).remarks())
                .isEqualTo("The Shura Speaker, Shura Council of Qatar");
        assertThat(entities.get(0).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(0).images().get(0).url())
                .isEqualTo(
                        "https://shura-cdn.azureedge.net/-/media/Shura_Members_2021_2025/1.jpg"
                                + "?h=567&iar=0&w=449&hash=8FAF50C006F6508448F994BE5F7D2F1E");
        assertThat(entities.get(1).primaryName().fullName())
                .isEqualTo("Hamda bint Hassan bin Abdulrahman Abu Za aan Al-Sulaiti");
        assertThat(entities.get(1).remarks())
                .isEqualTo("The Deputy Speaker, Shura Council of Qatar");
        assertThat(entities.get(1).gender()).isNull();
    }

    @Test
    void shouldDescribeAMemberWhenTheCardHasNoOtherOffice() throws Exception {
        SanctionedEntity m = sample().get(2);

        assertThat(m.id()).isEqualTo("qa-shura-54-17-he-dr-sultan-bin-hassan--aldosari");
        assertThat(m.primaryName().fullName()).isEqualTo("Sultan bin Hassan Al-Dabit Al-Dosari");
        assertThat(m.remarks()).isEqualTo("Member of the Shura Council of Qatar");
    }

    @Test
    void shouldSetFemaleWhenTheNameIsStyledMs() throws Exception {
        SanctionedEntity m = sample().get(6);

        assertThat(m.primaryName().fullName()).isEqualTo("Amina bint Youssef Al-Jaidah");
        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> QaShuraCouncilProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
