package dev.sieve.ingest.sg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SgTerroristsProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                SgTerroristsProviderTest.class.getResourceAsStream("/sg_tsfa_sample.html")) {
            return SgTerroristsProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadNamedIndividualsAndSkipDeletedItemsWhenTheScheduleIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "sg-tsfa-a",
                        "sg-tsfa-d",
                        "sg-tsfa-j",
                        "sg-tsfa-l",
                        "sg-tsfa-o",
                        "sg-tsfa-zn",
                        "sg-tsfa-zx",
                        "sg-tsfa-zzb");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                        });
    }

    @Test
    void shouldReadCitizenshipAndBirthDateWhenTheItemGivesThem() throws Exception {
        SanctionedEntity first = sample().get(0);

        assertThat(first.primaryName().fullName()).isEqualTo("Haji Ibrahim B Haji Maidin");
        assertThat(first.nationalities()).containsExactly("SG");
        assertThat(first.datesOfBirth()).containsExactly(LocalDate.of(1950, 10, 1));
        assertThat(first.identifiers()).isEmpty();
        assertThat(first.remarks())
                .isEqualTo(
                        "Haji Ibrahim B Haji Maidin (Singapore citizen) (Date of Birth: 1 October"
                                + " 1950)");
    }

    @Test
    void shouldAddThePassportWhenTheItemGivesOne() throws Exception {
        SanctionedEntity rahman = sample().get(4);

        assertThat(rahman.nationalities()).containsExactly("BD");
        assertThat(rahman.identifiers())
                .containsExactly(new Identifier(IdentifierType.PASSPORT, "BH0187173", "BD", null));
        assertThat(rahman.datesOfBirth()).containsExactly(LocalDate.of(1985, 3, 15));
    }

    @Test
    void shouldSplitTheAliasAndKeepBothDatesWhenTheDocumentsDisagree() throws Exception {
        SanctionedEntity anindia = sample().get(5);

        assertThat(anindia.primaryName().fullName()).isEqualTo("Anindia Afiyantari");
        assertThat(anindia.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Anin Dia Afiyan Tari");
        assertThat(anindia.nationalities()).containsExactly("ID");
        assertThat(anindia.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.PASSPORT, "B6594543"),
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.OTHER, "G6545158T"));
        assertThat(anindia.datesOfBirth())
                .containsExactly(LocalDate.of(1987, 4, 10), LocalDate.of(1986, 4, 10));
    }

    @Test
    void shouldDropAmendmentNotesWhenAnItemCarriesThem() throws Exception {
        SanctionedEntity tan = sample().get(7);

        assertThat(tan.primaryName().fullName()).isEqualTo("Tan Jun Jie");
        assertThat(tan.remarks())
                .isEqualTo("Tan Jun Jie (Singapore citizen) (Date of Birth: 19 March 2007)");
    }

    @Test
    void shouldFailWhenTheScheduleIsMissing() {
        assertThatThrownBy(() -> SgTerroristsProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
