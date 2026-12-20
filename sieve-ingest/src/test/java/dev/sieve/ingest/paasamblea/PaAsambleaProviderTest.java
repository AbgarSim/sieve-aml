package dev.sieve.ingest.paasamblea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaAsambleaProviderTest {

    private static final PaAsambleaProvider PROVIDER =
            new PaAsambleaProvider(URI.create("http://localhost/list"), HttpClient.newHttpClient());

    // Six of the 71 deputies of the real answer (read 2026-12-20); e-mail, photo and the nested
    // copy of each deputy set to null.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PaAsambleaProviderTest.class.getResourceAsStream("/pa_asamblea_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryDeputyWhenTheAnswerListsThem() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "pa-an-1", "pa-an-79", "pa-an-130", "pa-an-68", "pa-an-93", "pa-an-96");
        assertThat(sample()).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldMapTheDeputyWhenTheRecordIsComplete() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.primaryName().fullName()).isEqualTo("MARCOS ENRIQUE CASTILLERO BARAHONA");
        assertThat(e.primaryName().givenName()).isEqualTo("MARCOS ENRIQUE");
        assertThat(e.primaryName().familyName()).isEqualTo("CASTILLERO BARAHONA");
        assertThat(e.nationalities()).containsExactly("PA");
        assertThat(e.remarks())
                .isEqualTo(
                        "Deputy, National Assembly of Panama; party: Partido Revolucionario"
                                + " Democrático; province: Herrera; circuit: 6-3; alternates:"
                                + " Arenas Peña, Marcelino");
    }

    @Test
    void shouldCloseUpSpacesWhenTheNameOrPartyHasExtraOnes() throws Exception {
        SanctionedEntity e = sample().get(2);

        assertThat(e.primaryName().fullName()).isEqualTo("GRACIELA MERCEDES HERNÁNDEZ LACAYO");
        assertThat(e.primaryName().givenName()).isEqualTo("GRACIELA MERCEDES");
        assertThat(e.remarks())
                .contains("party: Partido Movimiento Otro Camino; province")
                .endsWith("alternates: Pedro Quijano Mérida");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoDeputies() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"data\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
