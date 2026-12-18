package dev.sieve.ingest.nltk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class NlTweedeKamerProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                NlTweedeKamerProviderTest.class.getResourceAsStream(
                        "/nl_tweede_kamer_sample.json")) {
            return NlTweedeKamerProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void readsEverySittingMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("nl-mp-65381", "nl-mp-4962", "nl-mp-65410");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Ranjith Clemminck");
        assertThat(m.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Danny Ranjith Franciscus Clemminck");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1986, 1, 12));
        assertThat(m.placesOfBirth()).containsExactly("Ratnapura, Sri Lanka");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("NL");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of the Netherlands; seat since"
                                + " 2025-11-12");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void keepsTheSurnamePrefix() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Tom van der Lee");
        assertThat(m.primaryName().familyName()).isEqualTo("van der Lee");
        assertThat(m.aliases()).isEmpty();
    }

    @Test
    void namesTheParliamentaryGroup() throws IOException {
        String json =
                "{\"value\":[{\"Van\":\"2025-11-12T00:00:00+01:00\",\"Persoon\":{\"Nummer\":1,"
                        + "\"Roepnaam\":\"Test\",\"Achternaam\":\"Person\"},\"FractieZetel\":"
                        + "{\"Fractie\":{\"Afkorting\":\"ABC\",\"NaamNL\":\"Example group\"}}}]}";

        assertThat(NlTweedeKamerProvider.parse(MAPPER.readTree(json)).get(0).remarks())
                .isEqualTo(
                        "Member of the House of Representatives of the Netherlands; group:"
                                + " Example group; seat since 2025-11-12");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(() -> NlTweedeKamerProvider.parse(MAPPER.readTree("{\"value\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
