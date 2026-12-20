package dev.sieve.ingest.smconsiglio;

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

class SmConsiglioProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                SmConsiglioProviderTest.class.getResourceAsStream("/sm_consiglio_sample.html")) {
            return SmConsiglioProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
        }
    }

    @Test
    void shouldReadRegentsAndCouncillorsWhenParsingTheList() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sm-cgg-17166371",
                        "sm-cgg-17166293",
                        "sm-cgg-17186790",
                        "sm-cgg-17166239",
                        "sm-cgg-17186578",
                        "sm-cgg-17166306",
                        "sm-cgg-17166304",
                        "sm-cgg-17141949");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.SM_CONSIGLIO_GRANDE_E_GENERALE);
                            assertThat(e.nationalities()).containsExactly("SM");
                        });
    }

    @Test
    void shouldKeepTheOfficeWhenReadingACaptainRegent() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Gerardo Giovagnoli");
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Great and General Council of San Marino; Capitano Reggente;"
                                + " group: Partito dei Socialisti e dei Democratici");
        assertThat(s.images().get(0).url())
                .isEqualTo(
                        "https://www.consigliograndeegenerale.sm/contents/instance18/files/photo/"
                                + "17025860_17000062_GerardoGiovagnol.jpg");
    }

    @Test
    void shouldSplitGivenAndFamilyNameWhenTheCardNamesTheFamily() throws IOException {
        SanctionedEntity s = sample().get(5);

        assertThat(s.primaryName().fullName()).isEqualTo("Gian Nicola Berti");
        assertThat(s.primaryName().givenName()).isEqualTo("Gian Nicola");
        assertThat(s.primaryName().familyName()).isEqualTo("Berti");
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Great and General Council of San Marino; group: Alleanza"
                                + " Riformista");
        assertThat(sample().get(7).remarks()).contains("; Consigliere Indipendente; group:");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> SmConsiglioProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
