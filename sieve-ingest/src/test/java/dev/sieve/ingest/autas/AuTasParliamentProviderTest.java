package dev.sieve.ingest.autas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuTasParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuTasParliamentProviderTest.class.getResourceAsStream(
                        "/au_tas_parliament_sample.html")) {
            return AuTasParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadBothHousesOnceWhenTheMenuAndCardsRepeatMembers() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-tas-lc-rosemary-armitage",
                        "au-tas-lc-the-honourable-clare-glade-wright",
                        "au-tas-lc-the-honourable-cassy-oconnor2",
                        "au-tas-lc-megan-webb",
                        "au-tas-ha-eric-abetz",
                        "au-tas-ha-tabatha-badger",
                        "au-tas-ha-carlo-di-falco",
                        "au-tas-ha-david-obyrne",
                        "au-tas-ha-jeremy-rockliff",
                        "au-tas-ha-rosalie-woodruff");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldShortenTheHonourableWhenTheNameStartsWithIt() throws Exception {
        SanctionedEntity member = sample().get(2);

        assertThat(member.primaryName().fullName()).isEqualTo("Cassy O'Connor");
        assertThat(member.primaryName().title()).isEqualTo("Hon");
        assertThat(member.primaryName().familyName()).isEqualTo("O'Connor");
        assertThat(member.remarks()).isEqualTo("Member of the Tasmanian Legislative Council");
    }

    @Test
    void shouldTakeTheLastWordAsFamilyNameWhenTheNameHasSeveral() throws Exception {
        SanctionedEntity member = sample().get(6);

        assertThat(member.primaryName().fullName()).isEqualTo("Carlo Di Falco");
        assertThat(member.primaryName().givenName()).isEqualTo("Carlo Di");
        assertThat(member.primaryName().title()).isNull();
        assertThat(member.remarks()).isEqualTo("Member of the Tasmanian House of Assembly");
    }

    @Test
    void shouldFailWhenThePageLinksOnlyOneHouse() {
        assertThatThrownBy(
                        () ->
                                AuTasParliamentProvider.parse(
                                        "<a href=\"https://www.parliament.tas.gov.au/house-of-assembly/currentmembers/x-y\">X"
                                                + " Y</a>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
