package dev.sieve.ingest.uyparlamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UyParlamentoProviderTest {

    // Six of the 129 cards of the real page (read 2026-12-20); photos and e-mail links removed.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UyParlamentoProviderTest.class.getResourceAsStream("/uy_parlamento_sample.html")) {
            return UyParlamentoProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryLegislatorWhenThePageListsTitularsAndAlternates() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "uy-parl-carolina-cosse",
                        "uy-parl-florencia-abbondanza-mendaro",
                        "uy-parl-pablo-abdala",
                        "uy-parl-lilian-abracinskas",
                        "uy-parl-sebastian-andujar",
                        "uy-parl-eduardo-antonini");
        assertThat(sample()).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldKeepTheOfficeWhenTheLegislatorHoldsOne() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.primaryName().fullName()).isEqualTo("Carolina Cosse");
        assertThat(e.nationalities()).containsExactly("UY");
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the General Assembly of Uruguay; chamber: Cámara de Senadores;"
                                + " office: Presidenta; party: PARTIDO FRENTE AMPLIO");
    }

    @Test
    void shouldNoteWhomTheAlternateReplacesWhenTheCardIsAnAlternate() throws Exception {
        SanctionedEntity e = sample().get(5);

        assertThat(e.remarks())
                .startsWith(
                        "Alternate serving in the General Assembly of Uruguay; chamber: Cámara de"
                                + " Senadores; department: MALDONADO; party: PARTIDO FRENTE"
                                + " AMPLIO; ")
                .endsWith(
                        "sustituye al Senador Fratti, Alfredo durante el pasaje a Ministro o"
                                + " Subsecretario desde el 02/03/2025");
    }

    @Test
    void shouldReadTheDepartmentWhenTheTitularHasOne() throws Exception {
        assertThat(sample().get(4).remarks())
                .isEqualTo(
                        "Member of the General Assembly of Uruguay; chamber: Cámara de"
                                + " Representantes; department: CANELONES; party: PARTIDO"
                                + " NACIONAL");
    }

    @Test
    void shouldFailWhenThePageHasNoLegislators() {
        assertThatThrownBy(() -> UyParlamentoProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
