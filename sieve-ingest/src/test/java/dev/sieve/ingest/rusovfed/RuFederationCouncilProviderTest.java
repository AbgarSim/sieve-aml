package dev.sieve.ingest.rusovfed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RuFederationCouncilProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                RuFederationCouncilProviderTest.class.getResourceAsStream(
                        "/ru_federation_council_sample.html")) {
            return RuFederationCouncilProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEachSenatorOnceWhenACardRepeats() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ru-fc-1713",
                        "ru-fc-453",
                        "ru-fc-1286",
                        "ru-fc-1790",
                        "ru-fc-1434",
                        "ru-fc-306");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.RU_FEDERATION_COUNCIL);
                            assertThat(e.nationalities()).containsExactly("RU");
                            assertThat(e.images()).isEmpty();
                        });
    }

    @Test
    void shouldSplitTheNameWhenTheFamilyNameIsInBold() throws IOException {
        SanctionedEntity s = sample().get(1);

        assertThat(s.primaryName().fullName()).isEqualTo("Anatoly Artamonov");
        assertThat(s.primaryName().givenName()).isEqualTo("Anatoly");
        assertThat(s.primaryName().familyName()).isEqualTo("Artamonov");
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Federation Council of Russia; region as named by the"
                                + " Council: Kaluga Region");
    }

    @Test
    void shouldDecodeEntitiesWhenTheRegionNameHasAnApostrophe() throws IOException {
        assertThat(sample().get(3).remarks()).endsWith("Council: Lugansk People's Republic");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> RuFederationCouncilProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
