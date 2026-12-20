package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsTnTerminatedProvidersProviderTest {

    private static final UsTnTerminatedProvidersProvider PROVIDER =
            new UsTnTerminatedProvidersProvider(
                    URI.create("http://localhost/feed.json"), HttpClient.newHttpClient());

    // Ten of the 21 rows of TennCare's feed as read on 2026-12-20, unchanged.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsTnTerminatedProvidersProviderTest.class.getResourceAsStream(
                        "/us_tn_tenncare_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRowWhenFeedIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(10);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(7);
        assertThat(all)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT));
    }

    @Test
    void shouldMapPersonWithNpiWhenFirstNameIsGiven() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-tn-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_TN_TERMINATED_PROVIDERS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Kenneth Clabough");
        assertThat(e.primaryName().givenName()).isEqualTo("Kenneth");
        assertThat(e.primaryName().familyName()).isEqualTo("Clabough");
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(i -> assertThat(i.value()).isEqualTo("1043631401"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2015-10-30T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Terminated by TennCare from 2015-10-30; reason: Failure to disclose"
                                + " required information");
    }

    @Test
    void shouldMapBusinessWhenFirstNameIsEmpty() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName())
                .isEqualTo("The Rainbow Center of Children & Adolescent");
        assertThat(e.primaryName().givenName()).isNull();
    }

    @Test
    void shouldDropNpiWhenListedAsNotApplicable() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.primaryName().fullName()).isEqualTo("Amber Carney");
        assertThat(e.identifiers()).isEmpty();
        assertThat(sample().get(9).listedDate()).isEqualTo(Instant.parse("2026-01-05T00:00:00Z"));
    }

    @Test
    void shouldFailWhenFeedHasNoDataArray() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"rows\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
