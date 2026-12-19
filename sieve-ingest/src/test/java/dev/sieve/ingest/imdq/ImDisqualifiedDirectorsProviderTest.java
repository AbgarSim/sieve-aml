package dev.sieve.ingest.imdq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ImDisqualifiedDirectorsProviderTest {

    @Test
    void shouldReadEverySectionAsDebarredIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities).hasSize(12);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .startsWith("Adrian Benedict Sacco", "Alan Louis", "Craig Carroll")
                .endsWith("Richard Ian Kissack", "Wendy Elizabeth Megson");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.IM_DISQUALIFIED_DIRECTORS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).matches("im-dq-[0-9a-f]{12}");
                            assertThat(e.datesOfBirth()).hasSize(1);
                            assertThat(e.listedDate()).isNotNull();
                            assertThat(e.addresses()).isEmpty();
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldParseBirthDatesWrittenInEachStyle() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities.get(0).datesOfBirth()).containsExactly(LocalDate.of(1966, 8, 11));
        assertThat(entities.get(9).datesOfBirth()).containsExactly(LocalDate.of(1951, 9, 13));
        assertThat(entities.get(11).datesOfBirth()).containsExactly(LocalDate.of(1961, 1, 11));
    }

    @Test
    void shouldKeepTermsInRemarksAndStartAsListingDate() throws Exception {
        SanctionedEntity louis = parseSample().get(1);

        assertThat(louis.listedDate()).isEqualTo(Instant.parse("2019-04-29T00:00:00Z"));
        assertThat(louis.remarks())
                .isEqualTo(
                        "Means: Disqualification Order; Period: 12 Years 0 Months 0 Days;"
                                + " Dates: From 29 April 2019 to 28 April 2031; Particulars:"
                                + " Sections 4 and 5 Company Officers (Disqualification) Act 2009;"
                                + " Notes: Order made 8 April 2019. Court ref: CHP 16/0073");
    }

    @Test
    void shouldFailWhenPageHasNoSections() {
        byte[] html =
                "<html><body><p>Maintenance</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new ImDisqualifiedDirectorsProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                ImDisqualifiedDirectorsProviderTest.class.getResourceAsStream(
                        "/im_disqualified_directors_sample.html")) {
            return new ImDisqualifiedDirectorsProvider().parseResponse(in.readAllBytes());
        }
    }
}
