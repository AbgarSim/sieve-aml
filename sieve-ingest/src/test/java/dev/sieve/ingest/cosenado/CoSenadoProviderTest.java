package dev.sieve.ingest.cosenado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoSenadoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                CoSenadoProviderTest.class.getResourceAsStream("/co_senado_sample.html")) {
            return CoSenadoProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEverySenatorOnce() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "co-sen-8232bccff9a6",
                        "co-sen-d7798b5b4c9b",
                        "co-sen-00418cd97831",
                        "co-sen-23abf37686bd");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws Exception {
        SanctionedEntity s = sample().get(1);

        assertThat(s.primaryName().fullName()).isEqualTo("Laura Cristina Ahumada García");
        assertThat(s.primaryName().givenName()).isEqualTo("Laura Cristina");
        assertThat(s.primaryName().familyName()).isEqualTo("Ahumada García");
        assertThat(s.primaryName().script()).isEqualTo(ScriptType.LATIN);
        assertThat(s.nationalities()).containsExactly("CO");
        assertThat(s.datesOfBirth()).isEmpty();
        assertThat(s.remarks())
                .isEqualTo("Member of the Senate of Colombia; party: Pacto Histórico");
    }

    @Test
    void keepsSurnameParticlesInTheFamilyName() throws Exception {
        SanctionedEntity s = sample().get(2);

        assertThat(s.primaryName().familyName()).isEqualTo("De La Hoz García");
        assertThat(s.primaryName().givenName()).isEqualTo("Orlando Miguel");
    }

    @Test
    void doesNotTakeTheOfficeForTheParty() throws Exception {
        assertThat(sample().get(3).remarks())
                .isEqualTo("Member of the Senate of Colombia; party: Partido de la U");
    }

    @Test
    void failsOnAPageWithoutSenators() {
        assertThatThrownBy(() -> CoSenadoProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
