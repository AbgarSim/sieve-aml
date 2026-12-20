package dev.sieve.ingest.tlparlamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TlParlamentoProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                TlParlamentoProviderTest.class.getResourceAsStream("/tl_parliament_sample.html")) {
            return TlParlamentoProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenThePageHasPartyPanels() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(7);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "tl-mp-2",
                        "tl-mp-1",
                        "tl-mp-11",
                        "tl-mp-13",
                        "tl-mp-4",
                        "tl-mp-63",
                        "tl-mp-64");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("TL");
                        });
    }

    @Test
    void shouldGiveThePartyWhenTheMemberSitsInItsPanel() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Duarte Nunes");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Member of the National Parliament of Timor-Leste; party: CNRT");
        assertThat(entities.get(0).images().get(0).url())
                .isEqualTo(
                        "https://www.parlamento.tl/storage/deputados/fotos/01KC321047X6T55BGPW95BMNEV.jpg");
        assertThat(entities.get(4).primaryName().fullName())
                .isEqualTo("Maria Angelina Lopes Sarmento");
        assertThat(entities.get(4).remarks()).endsWith("party: PLP");
    }

    @Test
    void shouldKeepTheNicknameAsAWeakAliasWhenTheNameQuotesOne() throws Exception {
        SanctionedEntity m = sample().get(6);

        assertThat(m.primaryName().fullName()).isEqualTo("Helder Freitas");
        assertThat(m.aliases()).hasSize(1);
        assertThat(m.aliases().get(0).fullName()).isEqualTo("Kamarudin");
        assertThat(m.aliases().get(0).strength()).isEqualTo(NameStrength.WEAK);
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> TlParlamentoProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
