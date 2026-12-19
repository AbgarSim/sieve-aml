package dev.sieve.ingest.debr;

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

class DeBundesratProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                DeBundesratProviderTest.class.getResourceAsStream("/de_bundesrat_sample.html")) {
            return DeBundesratProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheMembersPage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "de-br-rp-ahnen-doris",
                        "de-br-mv-backhaus-till",
                        "de-br-be-badenberg-felor",
                        "de-br-sl-barke-juergen",
                        "de-br-rp-baetzing-lichtenthaeler-sabine",
                        "de-br-bw-bayaz-danyal");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.DE_BUNDESRAT);
                            assertThat(e.nationalities()).containsExactly("DE");
                        });
    }

    @Test
    void shouldDropAcademicTitlesWhenReadingTheName() throws IOException {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Doris Ahnen",
                        "Till Backhaus",
                        "Felor Badenberg",
                        "Jürgen Barke",
                        "Sabine Bätzing-Lichtenthäler",
                        "Danyal Bayaz");
    }

    @Test
    void shouldKeepStateOfficesAndPartyWhenReadingAMember() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Bundesrat of Germany for Rheinland-Pfalz; Staatsministerin"
                                + " des Landes Rheinland-Pfalz; Ministerin der Finanzen des Landes"
                                + " Rheinland-Pfalz; party: SPD");
        assertThat(s.images()).hasSize(1);
        assertThat(s.images().get(0).url())
                .isEqualTo(
                        "https://www.bundesrat.de/SharedDocs/bilder/personen/laender/rp/ahnen.jpg"
                                + "?__blob=normal&v=9");
        assertThat(sample().get(5).remarks()).endsWith("; party: BÜNDNIS 90/DIE GRÜNEN");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> DeBundesratProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
