package dev.sieve.ingest.kyjudges;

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

class KyGrandCourtJudgesProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KyGrandCourtJudgesProviderTest.class.getResourceAsStream(
                        "/ky_grand_court_judges_sample.html")) {
            return KyGrandCourtJudgesProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadSittingAndFormerJudgesWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ky-gcj-7626",
                        "ky-gcj-7618",
                        "ky-gcj-10633",
                        "ky-gcj-19320",
                        "ky-gcj-7639",
                        "ky-gcj-7629",
                        "ky-gcj-7621");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities.subList(0, 4))
                .allSatisfy(
                        e ->
                                assertThat(e.remarks())
                                        .startsWith(
                                                "Judge of the Grand Court of the Cayman Islands;"));
        assertThat(entities.subList(4, 7))
                .allSatisfy(
                        e ->
                                assertThat(e.remarks())
                                        .startsWith(
                                                "Former Judge of the Grand Court of the Cayman"
                                                        + " Islands;"));
    }

    @Test
    void shouldDropStyleAndPostNominalsWhenReadingTheName() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Richard Williams",
                        "David Charles Doyle",
                        "Emma Peters",
                        "Mark Phillips",
                        "Nigel Clifford",
                        "Robert McMillan",
                        "Nicholas Segal");
        assertThat(entities.get(1).remarks())
                .isEqualTo(
                        "Judge of the Grand Court of the Cayman Islands; styled Hon. Justice David"
                                + " Charles Doyle CBE");
    }

    @Test
    void shouldAddTheFamiliarNameAsAliasWhenItIsInBrackets() throws IOException {
        SanctionedEntity m = sample().get(5);

        assertThat(m.aliases()).extracting(NameInfo::fullName).containsExactly("Robin McMillan");
        assertThat(sample().get(0).aliases()).isEmpty();
    }

    @Test
    void shouldLinkThePhotoToTheJudgesPageWhenTheCardHasOne() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.url())
                                    .isEqualTo(
                                            "https://judicial.ky/wp-content/uploads/"
                                                    + "richard-williams-col.jpg");
                            assertThat(i.pageUrl())
                                    .isEqualTo(
                                            "https://judicial.ky/team/"
                                                    + "hon-justice-richard-n-williams/");
                        });
    }

    @Test
    void shouldFailWhenThePageHasNoJudges() {
        assertThatThrownBy(() -> KyGrandCourtJudgesProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
