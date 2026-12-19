package dev.sieve.ingest.ggdq;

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
import java.util.List;
import org.junit.jupiter.api.Test;

class GgDisqualifiedDirectorsProviderTest {

    @Test
    void shouldReadEveryTableRowAsDebarredIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Adrian Lee Galliers",
                        "Michael Joseph Peter Doyle",
                        "Belinda Lanyon",
                        "Peter Edward Dawson-Ball",
                        "Ross Stuart Gledhill",
                        "Miles Bishop-White");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.GG_DISQUALIFIED_DIRECTORS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).matches("gg-dq-[0-9a-f]{12}");
                            assertThat(e.programs()).hasSize(1);
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldKeepDisqualificationDateAsListingDateAndTermsInRemarks() throws Exception {
        SanctionedEntity gledhill = parseSample().get(4);

        assertThat(gledhill.listedDate()).isEqualTo(Instant.parse("2023-05-05T00:00:00Z"));
        assertThat(gledhill.remarks())
                .isEqualTo(
                        "Disqualified on 05.05.2023; Period: 8 years; Ends: 01.06.2031;"
                                + " Applicant: Registrar of Companies");
    }

    @Test
    void shouldFailWhenPageHasNoDisqualificationTable() {
        byte[] html =
                "<html><body><p>Page not found</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new GgDisqualifiedDirectorsProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                GgDisqualifiedDirectorsProviderTest.class.getResourceAsStream(
                        "/gg_disqualified_directors_sample.html")) {
            return new GgDisqualifiedDirectorsProvider().parseResponse(in.readAllBytes());
        }
    }
}
