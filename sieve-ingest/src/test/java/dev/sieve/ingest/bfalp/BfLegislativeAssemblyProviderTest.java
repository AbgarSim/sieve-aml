package dev.sieve.ingest.bfalp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BfLegislativeAssemblyProviderTest {

    private static String sample() throws IOException {
        try (InputStream in =
                BfLegislativeAssemblyProviderTest.class.getResourceAsStream(
                        "/bf_legislative_assembly_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldReadEveryDeputyOnceWhenThePresidentIsAlsoInTheGrid() throws Exception {
        List<SanctionedEntity> entities = BfLegislativeAssemblyProvider.parse(sample());

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "BAILOU Assita B. Françoise Romaine",
                        "BAKYONO/BAYALA Estelle",
                        "BALBONE Boubacar",
                        "BOUGOUMA Ousmane",
                        "COULIBALY Sié Francois d'Assise",
                        "OUEDRAOGO/COMPAORE Sabine",
                        "ZONGO Sayouba");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("bf-alp-[0-9a-f]{12}");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("BF");
                        });
    }

    @Test
    void shouldNoteTheOfficeWhenTheDeputyPresidesTheAssembly() throws Exception {
        List<SanctionedEntity> entities = BfLegislativeAssemblyProvider.parse(sample());

        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Member of the Legislative Assembly of the People of Burkina Faso;"
                                + " Président de l'Assemblée législative du peuple");
        assertThat(entities.get(2).remarks())
                .isEqualTo("Member of the Legislative Assembly of the People of Burkina Faso");
    }

    @Test
    void shouldKeepEachFamilyNameAsAnAliasWhenTheNameHoldsASlash() throws Exception {
        SanctionedEntity m = BfLegislativeAssemblyProvider.parse(sample()).get(1);

        assertThat(m.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("BAKYONO Estelle", "BAYALA Estelle");
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://www.assembleenationale.bf/storage/Photos/"
                                + "zBsHfNHgMRCENnOStK7Jby2guorxjYQD4ki58JuM.jpg");
    }

    @Test
    void shouldFailWhenThePageListsNoDeputies() {
        assertThatThrownBy(() -> BfLegislativeAssemblyProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
