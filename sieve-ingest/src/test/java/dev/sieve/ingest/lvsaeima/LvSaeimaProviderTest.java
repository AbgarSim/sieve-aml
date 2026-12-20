package dev.sieve.ingest.lvsaeima;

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

class LvSaeimaProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                LvSaeimaProviderTest.class.getResourceAsStream("/lv_saeima_sample.html")) {
            return LvSaeimaProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadCurrentDeputiesOnceWhenCardsRepeat() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "lv-saeima-15-liene-apine",
                        "lv-saeima-15-maija-armaneva",
                        "lv-saeima-15-valters-bolevics",
                        "lv-saeima-15-linda-liepina",
                        "lv-saeima-15-ivars-abolins",
                        "lv-saeima-15-natalija-abola");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldGiveNamesConstituencyAndFactionWhenTheCardHasThem() throws IOException {
        SanctionedEntity d = sample().get(1);

        assertThat(d.primaryName().fullName()).isEqualTo("Maija Armaņeva");
        assertThat(d.primaryName().givenName()).isEqualTo("Maija");
        assertThat(d.primaryName().familyName()).isEqualTo("Armaņeva");
        assertThat(d.nationalities()).containsExactly("LV");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Saeima of Latvia for Rīga; faction: Frakcija LATVIJA"
                                + " PIRMAJĀ VIETĀ");
    }

    @Test
    void shouldMarkTemporaryMandatesWhenTheDeputyIsASubstitute() throws IOException {
        assertThat(sample().get(2).remarks())
                .startsWith("Member of the Saeima of Latvia (temporary mandate) for Rīga");
    }

    @Test
    void shouldKeepUnaffiliatedDeputiesWhenTheyHaveNoFaction() throws IOException {
        assertThat(sample().get(3).remarks())
                .endsWith("; faction: Pie frakcijām nepiederošie deputāti");
        assertThat(sample().get(4).remarks()).endsWith("; faction: Frakcija “Nacionālā apvienība”");
    }

    @Test
    void shouldFailWhenThePageHasNoCurrentDeputies() {
        assertThatThrownBy(() -> LvSaeimaProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
