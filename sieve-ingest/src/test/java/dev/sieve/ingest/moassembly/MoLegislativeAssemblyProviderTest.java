package dev.sieve.ingest.moassembly;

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

class MoLegislativeAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MoLegislativeAssemblyProviderTest.class.getResourceAsStream(
                        "/mo_legislature_sample.html")) {
            return MoLegislativeAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenThePageGroupsThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities.get(0).id()).isEqualTo("mo-al-ms3556a3");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("MO");
                        });
    }

    @Test
    void shouldUseTheLatinNameAndKeepTheChineseNameWhenBothAreGiven() throws Exception {
        SanctionedEntity d = sample().get(1);

        assertThat(d.primaryName().fullName()).isEqualTo("José Maria Pereira Coutinho");
        assertThat(d.aliases()).hasSize(1);
        assertThat(d.aliases().get(0).fullName()).isEqualTo("高天賜");
        assertThat(d.aliases().get(0).script()).isEqualTo(ScriptType.CJK);
    }

    @Test
    void shouldGiveTheWayTheSeatWasTakenWhenTheDeputyIsInAGroup() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the Legislative Assembly of Macao"
                                + " (Deputados eleitos por sufrágio directo)");
        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("Ho Ion Sang");
        assertThat(entities.get(3).remarks())
                .endsWith("(Deputados eleitos por sufrágio indirecto)");
        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Cheong Weng Chon");
        assertThat(entities.get(5).remarks())
                .endsWith("(Deputados nomeados pelo Chefe do Executivo)");
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(() -> MoLegislativeAssemblyProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
