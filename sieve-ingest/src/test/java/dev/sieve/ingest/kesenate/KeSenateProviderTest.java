package dev.sieve.ingest.kesenate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeSenateProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeSenateProviderTest.class.getResourceAsStream("/ke_senate_page0.html")) {
            String page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return KeSenateProvider.parse(List.of(page, page));
        }
    }

    @Test
    void readsEachSenatorOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ke-sen-sen-sifuna-edwin-watenya",
                        "ke-sen-sen-dr-khalwale-boni",
                        "ke-sen-sen-ali-ibrahim-roba-egh-mp",
                        "ke-sen-sen-beatrice-akinyi-ogolla");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Ali Ibrahim Roba");
        assertThat(m.primaryName().givenName()).isNull();
        assertThat(m.primaryName().familyName()).isNull();
        assertThat(m.nationalities()).containsExactly("KE");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(m.remarks())
                .isEqualTo("Member of the Senate of Kenya (elected); county: Mandera; party: UDM");
    }

    @Test
    void readsNominatedSenatorsWithoutACounty() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.primaryName().fullName()).isEqualTo("Beatrice Akinyi Ogolla");
        assertThat(m.remarks()).isEqualTo("Member of the Senate of Kenya (nominated); party: ODM");
    }

    @Test
    void dropsTitlesAndHonours() {
        assertThat(KeSenateProvider.cleanName("Sen. (Dr.) Khalwale Boni"))
                .isEqualTo("Khalwale Boni");
        assertThat(KeSenateProvider.cleanName("Sen. Boy Issa Juma, CBS"))
                .isEqualTo("Boy Issa Juma");
        assertThat(KeSenateProvider.cleanName("Sen. Ali Ibrahim Roba, EGH, MP"))
                .isEqualTo("Ali Ibrahim Roba");
    }

    @Test
    void failsOnAPageWithoutSenators() {
        assertThatThrownBy(() -> KeSenateProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
