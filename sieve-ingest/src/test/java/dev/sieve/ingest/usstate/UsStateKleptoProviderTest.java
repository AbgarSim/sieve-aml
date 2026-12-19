package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsStateKleptoProviderTest {

    @Test
    void shouldReadYearPagesFromDropDownMenu() throws Exception {
        List<String> urls = UsStateKleptoProvider.yearUrls(read("/us_state_klepto_sample.html"));

        assertThat(urls).hasSize(6);
        assertThat(urls.get(0))
                .isEqualTo(
                        "https://www.state.gov/reports/report-to-congress-on-anti-kleptocracy-and-human-rights-visa-restrictions-public-listing/public-listing-fiscal-year-2018/");
        assertThat(urls.get(5)).endsWith("public-listing-fiscal-year-2023/");
    }

    @Test
    void shouldReadEveryDesignationWhenPagesMixListsAndParagraphs() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(20);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.US_STATE_KLEPTO);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.id()).startsWith("us-klepto-");
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                            assertThat(e.programs()).isNotEmpty();
                        });
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .noneMatch(n -> n.contains("Section 7031") || n.contains("INELIGIBILITY"));
    }

    @Test
    void shouldKeepCountryGroundAndRelationshipWhenEntryIsFamilyMember() throws Exception {
        SanctionedEntity ardjana = byName("Ardjana Llalla");

        assertThat(ardjana.nationalities()).containsExactly("AL");
        assertThat(ardjana.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("7031C-CORRUPTION");
        assertThat(ardjana.remarks())
                .isEqualTo(
                        "Public Listing, August 2017 – 2018: (1)(B) Public Designation. Ardjana"
                                + " Llalla is the spouse of Adriatik Llalla.");
    }

    @Test
    void shouldReadHumanRightsGroundWhenSubheadingSaysSo() throws Exception {
        assertThat(byName("Wasantha Karannagoda").programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("7031C-GVHR");
        assertThat(byName("Abdala Jaime Bucaram Ortiz Sr.").programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("7031C-CORRUPTION", "7031C-GVHR");
        assertThat(byName("Chau Puleak").programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("7031C-CORRUPTION");
    }

    @Test
    void shouldReadOddlyWrittenEntries() throws Exception {
        assertThat(byName("Liviu Nicolae Dragnea").nationalities()).containsExactly("RO");
        assertThat(byName("Uulkan Turgunova").nationalities()).containsExactly("KG");
        assertThat(byName("Nikola Gruevski").nationalities()).containsExactly("MK");
        assertThat(byName("Valeria Jose Vargas Smith").remarks()).contains("(1)(C)");
        assertThat(byName("Genc Merko").nationalities()).containsExactly("MK");
        assertThat(byName("Ali Hemmatian").nationalities()).containsExactly("IR");
        assertThat(byName("Abdala Jaime Bucaram Pulley Jr.").id()).startsWith("us-klepto-");
    }

    @Test
    void shouldKeepBracketedAkaAsAliasWhenNameHasOne() throws Exception {
        SanctionedEntity karina = byName("Karina Ramzanovna Kadyrova");

        assertThat(karina.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Khadizhat Ramzanovna Kadyrova");
        assertThat(karina.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("7031C-GVHR");
    }

    @Test
    void shouldMergeRepeatedDesignationsWhenPagesListPersonTwice() throws Exception {
        String page = read("/us_state_klepto_2020_sample.html");

        assertThat(UsStateKleptoProvider.parse(List.of(page, page))).hasSize(5);
    }

    @Test
    void shouldReadListItemsWhenParagraphIsLeftOpenAroundList() {
        String page =
                "<h3>Actions Taken for Involvement in Significant Corruption</h3>"
                        + "<p>Intro<ol><li><b>Jane Example</b> (Ruritania) – (1)(B) Public"
                        + " Designation.</li></ol></p>";

        List<SanctionedEntity> entities = UsStateKleptoProvider.parse(List.of(page));

        assertThat(entities).hasSize(1);
        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Jane Example");
        assertThat(entities.get(0).nationalities()).isEmpty();
        assertThat(entities.get(0).remarks()).startsWith("Country: Ruritania");
    }

    private static SanctionedEntity byName(String name) throws IOException {
        return parse().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No entity named " + name));
    }

    private static List<SanctionedEntity> parse() throws IOException {
        return UsStateKleptoProvider.parse(
                List.of(
                        read("/us_state_klepto_2018_sample.html"),
                        read("/us_state_klepto_2020_sample.html"),
                        read("/us_state_klepto_2021_sample.html"),
                        read("/us_state_klepto_2022_sample.html"),
                        read("/us_state_klepto_2023_sample.html")));
    }

    private static String read(String resource) throws IOException {
        try (InputStream in = UsStateKleptoProviderTest.class.getResourceAsStream(resource)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
