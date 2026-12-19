package dev.sieve.ingest.alkuvendi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AlKuvendiProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                AlKuvendiProviderTest.class.getResourceAsStream("/al_kuvendi_sample.json")) {
            return AlKuvendiProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadOnlyCurrentDeputiesWhenEarlierLegislaturesAreListed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "al-mp-077c2b3b-11b6-4cb4-99a3-060a00fc752a",
                        "al-mp-4cbd34ba-1692-4cc5-a8ce-1956516d15d5",
                        "al-mp-017592f1-945e-46e3-8532-64bf6f3d9049",
                        "al-mp-1f86196d-5895-4074-995e-ac01774ba05f",
                        "al-mp-648fa7d6-cc9b-413a-ab40-0bb5e6e78d35",
                        "al-mp-d7039345-1c88-41d7-ba1e-0ce07565fd05");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("AL"));
    }

    @Test
    void shouldMapADeputyWhenAllFieldsArePresent() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Brunilda Haxhiu");
        assertThat(m.primaryName().givenName()).isEqualTo("Brunilda");
        assertThat(m.primaryName().familyName()).isEqualTo("Haxhiu");
        assertThat(m.primaryName().middleName()).isEqualTo("Nail");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1982, 7, 12));
        assertThat(m.remarks()).isEqualTo("Member of the Kuvendi (Albania); party: PD-ASHM");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://kuvendiwebfiles.blob.core.windows.net/"
                                                        + "webfiles/202510011210594850LRPH0535.JPG"));
    }

    @Test
    void shouldReadPlaceOfBirthAndDropPlaceholderFatherNameWhenGiven() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Tritan Shehu");
        assertThat(m.primaryName().middleName()).isNull();
        assertThat(m.placesOfBirth()).containsExactly("TIRANË");
        assertThat(m.datesOfBirth()).isEmpty();
    }

    @Test
    void shouldSkipDateOfBirthWhenTimeIsNotLocalMidnight() throws IOException {
        assertThat(sample().get(3).datesOfBirth()).isEmpty();
        assertThat(sample().get(4).datesOfBirth()).containsExactly(LocalDate.of(1973, 7, 5));
        assertThat(AlKuvendiProvider.date("0001-01-01T00:00:00")).isNull();
    }

    @Test
    void shouldFailWhenNoCurrentDeputyIsListed() {
        assertThatThrownBy(() -> AlKuvendiProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
