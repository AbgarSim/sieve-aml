package dev.sieve.ingest.uknca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UkNcaMostWantedProviderTest {

    private static final String BASE = "https://www.nationalcrimeagency.gov.uk";

    @Test
    void shouldReadEveryCardAsWantedIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Charlie Salisbury",
                        "Matthew Purves",
                        "Francis David Parker",
                        "Liam Michael Murray",
                        "Dean Eighteen",
                        "Jack Mayle",
                        "John James Jones",
                        "Daniel Dugic",
                        "Derek McGraw Ferguson");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.UK_NCA_MOST_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                            assertThat(e.images()).hasSize(1);
                        });
        assertThat(entities.get(0).id()).isEqualTo("uk-nca-charlie-salisbury");
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldKeepWantedForLinePhotoAndPersonPage() throws Exception {
        SanctionedEntity ferguson = parseSample().get(8);

        assertThat(ferguson.remarks())
                .isEqualTo("Wanted in connection with a murder in Glasgow in 2007");
        assertThat(ferguson.links())
                .containsExactly(
                        new EntityLink(
                                BASE + "/most-wanted/derek-mcgraw-ferguson",
                                "NCA most wanted page",
                                LinkKind.SOURCE_PAGE,
                                null));
        assertThat(parseSample().get(0).images())
                .containsExactly(
                        new EntityImage(
                                BASE
                                        + "/images/articles/most-wanted/intro-pics/Charlie%20Salisbury.png",
                                null,
                                BASE + "/most-wanted/charlie-salisbury",
                                "National Crime Agency",
                                null));
    }

    @Test
    void shouldFailWhenPageHasNoCards() {
        byte[] html =
                "<html><body><p>Maintenance</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new UkNcaMostWantedProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                UkNcaMostWantedProviderTest.class.getResourceAsStream(
                        "/gb_nca_most_wanted_sample.html")) {
            return new UkNcaMostWantedProvider().parseResponse(in.readAllBytes());
        }
    }
}
