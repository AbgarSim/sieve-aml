package dev.sieve.ingest.sashura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SaShuraProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                SaShuraProviderTest.class.getResourceAsStream("/sa_shura_sample.html")) {
            return SaShuraProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadLeadershipAndMembersWhenTheSecretaryIsNotAMember() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sa-shura-abdullah-bin-mohammed-bin-ibrahim-al-sheikh",
                        "sa-shura-dr-mishaal-bin-mohammad-al-salmi",
                        "sa-shura-hanan-abdulrahim-mutlaq-al-ahmadi",
                        "sa-shura-abdulaziz-bin-barakat-bin-khader-al-maliki",
                        "sa-shura-abdullah-bin-abdulaziz-bin-abdullah-bin-aifan",
                        "sa-shura-abdulrahman-bin-sanhat-bin-abdullah-al-harbi",
                        "sa-shura-al-jawhara-bint-fahd-bin-khalid-al-saud",
                        "sa-shura-ahoud-bint-sultan-bin-mohammed-al-shuhail",
                        "sa-shura-ziyad-bin-maashi-bin-dhuqan-al-atiyah");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("SA"));
    }

    @Test
    void shouldGiveTheOfficeWhenTheMemberLeadsTheCouncil() throws Exception {
        SanctionedEntity speaker = sample().get(0);

        assertThat(speaker.primaryName().fullName()).isEqualTo("Abdullah bin Mohammed Al-Sheikh");
        assertThat(speaker.remarks())
                .isEqualTo(
                        "Speaker of the Shura Council of Saudi Arabia; Member of the Shura Council of"
                                + " Saudi Arabia");
        assertThat(sample().get(2).remarks())
                .startsWith("Assistant of the Shura Council of Saudi Arabia;");
    }

    @Test
    void shouldKeepTitlesApartWhenACardHasThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).primaryName().fullName())
                .isEqualTo("Abdulaziz bin Barakat bin Khader Al-Maliki");
        assertThat(entities.get(3).primaryName().title()).isEqualTo("Eng.");
        assertThat(entities.get(5).primaryName().fullName())
                .isEqualTo("Abdulrahman bin Sanhat bin Abdullah Al-Harbi");
        assertThat(entities.get(5).primaryName().title()).isEqualTo("Maj. Gen. Dr.");
        assertThat(entities.get(6).primaryName().fullName())
                .isEqualTo("Al-Jawhara bint Fahd bin Khalid Al Saud");
        assertThat(entities.get(6).primaryName().title()).isEqualTo("H.R.H Princess.");
        assertThat(entities.get(6).remarks())
                .isEqualTo("Member of the Shura Council of Saudi Arabia");
    }

    @Test
    void shouldFailWhenThePageHasNoMemberCards() {
        assertThatThrownBy(() -> SaShuraProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
