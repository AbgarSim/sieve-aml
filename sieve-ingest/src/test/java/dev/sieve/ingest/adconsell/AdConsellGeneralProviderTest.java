package dev.sieve.ingest.adconsell;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdConsellGeneralProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                AdConsellGeneralProviderTest.class.getResourceAsStream(
                        "/ad_consell_general_sample.html")) {
            return AdConsellGeneralProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryCouncillorAndSkipTheIntroductionWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ad-cg-Carles_Ensenyat_Reig",
                        "ad-cg-Sandra_Codina_Tort",
                        "ad-cg-Maria_Angels_Ache_Feliu",
                        "ad-cg-Carolina_Puig_Montes",
                        "ad-cg-Meritxell_Alcobe_Font",
                        "ad-cg-Noemi_Amador_Perez",
                        "ad-cg-Pere_Baro_Rocamonde",
                        "ad-cg-Pol_Bartolome_Areny");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.AD_CONSELL_GENERAL);
                            assertThat(e.nationalities()).containsExactly("AD");
                            assertThat(e.images()).hasSize(1);
                        });
    }

    @Test
    void shouldKeepTheOfficeWhenTheCouncillorHoldsOne() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Carles Ensenyat Reig");
        assertThat(s.remarks())
                .isEqualTo("Member of the General Council of Andorra; Síndic General");
        assertThat(s.images().get(0).url())
                .isEqualTo(
                        "https://www.consellgeneral.ad/ca/composicio-actual/consellers-generals/"
                                + "Carles_Ensenyat_Reig/foto_thumb");
    }

    @Test
    void shouldReadGenderWhenTheTitleIsConsellerOrConsellera() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Noemí Amador Pérez");
        assertThat(entities.get(5).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(5).remarks()).isEqualTo("Member of the General Council of Andorra");
        assertThat(entities.get(6).primaryName().fullName()).isEqualTo("Pere Baró Rocamonde");
        assertThat(entities.get(6).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldFailWhenThePageHasNoCouncillors() {
        assertThatThrownBy(() -> AdConsellGeneralProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
