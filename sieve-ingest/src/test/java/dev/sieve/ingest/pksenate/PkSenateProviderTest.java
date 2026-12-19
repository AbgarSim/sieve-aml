package dev.sieve.ingest.pksenate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PkSenateProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PkSenateProviderTest.class.getResourceAsStream("/pk_senate_members_sample.html")) {
            return PkSenateProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEverySenatorOnceWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "pk-sen-1017",
                        "pk-sen-1050",
                        "pk-sen-950",
                        "pk-sen-979",
                        "pk-sen-1014",
                        "pk-sen-1020");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("PK");
                        });
    }

    @Test
    void shouldNameTheReplacedSenatorWhenRowSaysInVice() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Abdul Qudoos");
        assertThat(s.remarks())
                .isEqualTo(
                        "Senator (Pakistan); elected in place of Sarfaraz Ahmed Bugti;"
                                + " tenure: March 2021 to March 2027;"
                                + " party: Pakistan Peoples Party Parliamentarians (PPPP);"
                                + " province: Balochistan");
    }

    @Test
    void shouldReadTheOfficeWhenRowNamesOne() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(4).primaryName().fullName()).isEqualTo("Syed Yousaf Raza Gilani");
        assertThat(entities.get(4).remarks()).contains("; office: Chairman;");
        assertThat(entities.get(2).remarks()).contains("; office: Federal Minister;");
        assertThat(entities.get(1).remarks())
                .isEqualTo(
                        "Senator (Pakistan); tenure: March 2024 to March 2030;"
                                + " party: Jamiat Ulema-e-Islam Pakistan (JUIP);"
                                + " province: Balochistan");
    }

    @Test
    void shouldResolveThePhotoWhenRowHasOne() throws Exception {
        assertThat(sample().get(0).images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://senate.gov.pk/uploads/images/1716786934_344.jpg"));
    }

    @Test
    void shouldFailWhenPageHasNoSenatorsTable() {
        assertThatThrownBy(() -> PkSenateProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
