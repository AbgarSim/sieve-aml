package dev.sieve.ingest.ciassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CiNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                CiNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/ci_national_assembly_sample.pdf")) {
            return CiNationalAssemblyProvider.parse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadOneDeputyPerDateOfBirthWhenTheTableSpansPages() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(42);
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("ci-an-");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.CI_NATIONAL_ASSEMBLY);
                            assertThat(e.nationalities()).containsExactly("CI");
                            assertThat(e.datesOfBirth()).hasSize(1);
                        });
    }

    @Test
    void shouldKeepTheRowWhenTheConstituencyWraps() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("KOFFI AKA CHARLES");
        assertThat(d.datesOfBirth()).containsExactly(LocalDate.of(1962, 2, 5));
        assertThat(d.placesOfBirth()).containsExactly("OUAYE");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Côte d'Ivoire; constituency 001:"
                                + " ABOUDE, ATTOBROU, GUESSIGUIE, GRAND-MORIÉ, LOVIGUIE,"
                                + " ORESS-KROBOU, COMMUNES ET SOUS-PRÉFECTURES, AGBOVILLE"
                                + " SOUS-PRÉFECTURE; group or party: RHDP");
    }

    @Test
    void shouldJoinTheNameWhenItWrapsOrHasOnePart() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .contains("DIMBA", "KANGBE YAYORO CHARLES LOPEZ", "KOUAKOU-HABONOUAN LOUIS");
    }

    @Test
    void shouldCarryTheConstituencyWhenItContinuesOnTheNextPage() throws IOException {
        List<SanctionedEntity> entities = sample();
        SanctionedEntity fofana =
                entities.stream()
                        .filter(e -> e.primaryName().fullName().equals("FOFANA BEMA"))
                        .findFirst()
                        .orElseThrow();

        assertThat(fofana.remarks())
                .contains("; constituency 060:")
                .endsWith("; group or party: RHDP");
        assertThat(entities)
                .filteredOn(
                        e -> e.primaryName().fullName().equals("KOFFI KOUAKOU KOUHOURE LEANDRE"))
                .singleElement()
                .satisfies(e -> assertThat(e.remarks()).endsWith("; group or party: LE BUFFLE"));
    }

    @Test
    void shouldFailWhenTheFileIsNotAPdf() {
        assertThatThrownBy(() -> CiNationalAssemblyProvider.parse(new byte[] {1, 2, 3}))
                .isInstanceOf(IOException.class);
    }
}
