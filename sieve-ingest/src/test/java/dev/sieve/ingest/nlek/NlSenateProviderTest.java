package dev.sieve.ingest.nlek;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class NlSenateProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                NlSenateProviderTest.class.getResourceAsStream("/nl_senate_sample.html")) {
            return NlSenateProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheMembersPage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(8);
        assertThat(entities.get(0).id()).isEqualTo("nl-ek-r_van_aelst_den_uijl_ma_sp");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.NL_SENATE);
                            assertThat(e.nationalities()).containsExactly("NL");
                            assertThat(e.remarks()).doesNotContain("Woonplaats");
                        });
    }

    @Test
    void shouldDropTitlesAndDegreesWhenReadingTheName() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "R. van Aelst-den Uijl",
                        "E.B. van Apeldoorn",
                        "J. Bakker-Klein",
                        "W.T. van Ballekom",
                        "R. Baumgarten",
                        "A.J.A. Beukering",
                        "I.A. Bezaan",
                        "K. van Bijsterveld");
        assertThat(entities.get(1).primaryName().familyName()).isEqualTo("van Apeldoorn");
        assertThat(entities.get(1).primaryName().givenName()).isEqualTo("E.B.");
    }

    @Test
    void shouldDropTitlesThatLookLikeInitialsWhenReadingTheName() {
        assertThat(NlSenateProvider.name("Ir. ing. C.P.M. Moonen").fullName())
                .isEqualTo("C.P.M. Moonen");
        assertThat(NlSenateProvider.name("mr. C.A.H. van de Sanden LL.M.").fullName())
                .isEqualTo("C.A.H. van de Sanden");
        assertThat(NlSenateProvider.name("prof.dr. M.J. de Vries").familyName())
                .isEqualTo("de Vries");
    }

    @Test
    void shouldKeepGroupBirthDateAndPhotoWhenReadingAMember() throws IOException {
        SanctionedEntity s = sample().get(1);

        assertThat(s.remarks()).isEqualTo("Member of the Senate of the Netherlands; group: SP");
        assertThat(s.datesOfBirth()).containsExactly(LocalDate.of(1970, 3, 22));
        assertThat(s.images()).hasSize(1);
        assertThat(s.images().get(0).url())
                .startsWith("https://www.eerstekamer.nl/9370000/1/")
                .doesNotContain("&#38;");
        assertThat(s.images().get(0).pageUrl())
                .isEqualTo("https://www.eerstekamer.nl/persoon/prof_dr_e_b_van_apeldoorn_sp");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> NlSenateProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
