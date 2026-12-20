package dev.sieve.ingest.cyparl;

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

class CyParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                CyParliamentProviderTest.class.getResourceAsStream("/cy_parliament_sample.html")) {
            return CyParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberCardWhenThePageIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "cy-mp-34418",
                        "cy-mp-34370",
                        "cy-mp-34380",
                        "cy-mp-34401",
                        "cy-mp-34367",
                        "cy-mp-34368",
                        "cy-mp-34413",
                        "cy-mp-34410");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldSplitTheNameAndDecodePartyWhenTheCardIsRead() throws IOException {
        SanctionedEntity mp = sample().get(0);

        assertThat(mp.primaryName().fullName()).isEqualTo("DEMETRIOU Annita");
        assertThat(mp.primaryName().familyName()).isEqualTo("DEMETRIOU");
        assertThat(mp.primaryName().givenName()).isEqualTo("Annita");
        assertThat(mp.nationalities()).containsExactly("CY");
        assertThat(mp.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of Cyprus for Larnaca; party:"
                                + " Democratic Rally Party (DISY)");
    }

    @Test
    void shouldDecodeApostrophesAndKeepInitialsWhenListed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(4).remarks()).endsWith("; party: National People's Front (ELAM)");
        assertThat(entities.get(6).primaryName().givenName()).isEqualTo("Odysseas Ph.");
        assertThat(entities.get(6).primaryName().familyName()).isEqualTo("MICHAELIDES");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> CyParliamentProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
