package dev.sieve.ingest.tola;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ToLegislativeAssemblyProviderTest {

    private static String read(String name) throws Exception {
        try (InputStream in = ToLegislativeAssemblyProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return ToLegislativeAssemblyProvider.parse(
                read("/to_legislative_assembly_peoples_sample.html"),
                read("/to_legislative_assembly_nobles_sample.html"),
                read("/to_legislative_assembly_cabinet_sample.html"));
    }

    @Test
    void shouldMergeMinistersWithTheirSeatsWhenTheSlugRepeats() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "to-la-hon-tevita-fatafehi-puloka",
                        "to-la-hon-alvin-sika",
                        "to-la-hon-siaosi-ofa-ki-vahafolau-sovaleni",
                        "to-la-hon-dr-aisake-valu-eke",
                        "to-la-hon-esafe-hema-latu",
                        "to-la-lord-maafu",
                        "to-la-lord-fakafanua",
                        "to-la-hsh-prince-kalaniuvalu-fotofili",
                        "to-la-hrh-crown-prince-tupouto-a-ulukalala",
                        "to-la-hon-vika-sivoki-lavemaau");
        assertThat(entities.get(2).remarks())
                .isEqualTo(
                        "People's Representative in the Legislative Assembly of Tonga; Cabinet"
                                + " Minister of Tonga");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("TO");
                        });
    }

    @Test
    void shouldSplitOffTheStyleWhenTheNameStartsWithHonAndDr() throws Exception {
        SanctionedEntity member = sample().get(3);

        assertThat(member.primaryName().fullName()).isEqualTo("'Aisake Valu Eke");
        assertThat(member.primaryName().title()).isEqualTo("Hon. Dr");
    }

    @Test
    void shouldKeepNobleAndRoyalStylesWhenTheMemberIsANobleOrMinister() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Lord Ma'afu");
        assertThat(entities.get(5).remarks())
                .isEqualTo("Nobles' Representative in the Legislative Assembly of Tonga");
        assertThat(entities.get(8).primaryName().fullName())
                .isEqualTo("Crown Prince Tupouto'a 'Ulukalala");
        assertThat(entities.get(8).primaryName().title()).isEqualTo("HRH");
        assertThat(entities.get(8).remarks()).isEqualTo("Cabinet Minister of Tonga");
    }

    @Test
    void shouldFailWhenTheRepresentativesListsAreEmpty() throws Exception {
        String cabinet = read("/to_legislative_assembly_cabinet_sample.html");

        assertThatThrownBy(
                        () -> ToLegislativeAssemblyProvider.parse("<table></table>", "", cabinet))
                .isInstanceOf(ListIngestionException.class);
    }
}
