package dev.sieve.ingest.sgparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class SgParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                SgParliamentProviderTest.class.getResourceAsStream("/sg_parliament_sample.html")) {
            return SgParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMpWhenTheListIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sg-mp-abdul-muhaimin-bin-abdul-malik",
                        "sg-mp-alex-yam-ziming",
                        "sg-mp-azhar-othman",
                        "sg-mp-charlene-chan",
                        "sg-mp-christopher-de-souza",
                        "sg-mp-louis-chua-kheng-wee",
                        "sg-mp-lawrence-wong",
                        "sg-mp-pritam-singh");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("SG");
                        });
    }

    @Test
    void shouldSplitOffTheTitleWhenTheLinkCarriesOne() throws Exception {
        SanctionedEntity mp = sample().get(3);

        assertThat(mp.primaryName().fullName()).isEqualTo("Charlene Chen");
        assertThat(mp.primaryName().title()).isEqualTo("Dr");
        assertThat(mp.remarks())
                .isEqualTo("Member of the Parliament of Singapore for Tampines GRC");
    }

    @Test
    void shouldNameTheKindOfSeatWhenTheMpIsNominated() throws Exception {
        SanctionedEntity mp = sample().get(2);

        assertThat(mp.primaryName().fullName()).isEqualTo("Azhar Othman");
        assertThat(mp.remarks()).isEqualTo("Nominated Member of Parliament of Singapore");
    }

    @Test
    void shouldFailWhenThePageHasNoMps() {
        assertThatThrownBy(() -> SgParliamentProvider.parse("<ul class=\"list\"></ul>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
