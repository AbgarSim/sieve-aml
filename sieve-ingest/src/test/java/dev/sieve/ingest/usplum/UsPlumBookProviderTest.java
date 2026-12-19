package dev.sieve.ingest.usplum;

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

class UsPlumBookProviderTest {

    private static final UsPlumBookProvider PROVIDER =
            new UsPlumBookProvider(
                    URI.create("http://localhost/plum.csv"), HttpClient.newHttpClient());

    // Thirteen rows of OPM's full PLUM CSV download (read 2026-12-19, data as of June 15, 2026),
    // filled, vacant and historical, with a repeated row and a person holding two positions.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsPlumBookProviderTest.class.getResourceAsStream("/us_plum_book_sample.csv")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity withId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldKeepOnlyFilledPositionsWhenParsingSample() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(8);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.US_PLUM_BOOK);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                        });
        assertThat(all).extracting(e -> e.primaryName().fullName()).doesNotContain("ANDREW FOIS");
    }

    @Test
    void shouldMapPresidentialAppointee() throws Exception {
        SanctionedEntity e = withId("us-plum-163361");
        assertThat(e.primaryName().fullName()).isEqualTo("Gregory LoGerfo");
        assertThat(e.primaryName().givenName()).isEqualTo("Gregory");
        assertThat(e.primaryName().familyName()).isEqualTo("LoGerfo");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-05-20T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "COORDINATOR FOR COUNTERTERRORISM, WITH THE RANK AND STATUS OF AMBASSADOR"
                                + " AT LARGE, BUREAU OF COUNTERTERRORISM, DEPARTMENT OF STATE"
                                + " (appointment type PAS; pay plan EX, level IV; duty location"
                                + " Washington, DC; since 2026-05-20)");
    }

    @Test
    void shouldListEachFilledPositionWhenPersonHoldsSeveral() throws Exception {
        SanctionedEntity e = withId("us-plum-46025");
        assertThat(e.primaryName().fullName()).isEqualTo("WILLIAM COWEN");
        assertThat(e.remarks().split("\n")).hasSize(2);
        assertThat(e.remarks())
                .contains("placement Acting")
                .contains("REGIONAL DIRECTOR, REGION 21, LOS ANGELES, CALIFORNIA")
                .doesNotContain("GENERAL COUNSEL, OFFICE OF THE GENERAL COUNSEL");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2016-10-30T00:00:00Z"));
    }

    @Test
    void shouldMergeRepeatedRowsWhenPositionIsListedTwice() throws Exception {
        SanctionedEntity e = withId("us-plum-49475");
        assertThat(e.remarks().split("\n")).hasSize(1);
        assertThat(e.remarks()).contains("placement PTDO");
    }

    @Test
    void shouldShowTermExpiryWhenPublished() throws Exception {
        assertThat(withId("us-plum-155855").remarks()).contains("term expires 2028-02-26");
    }

    @Test
    void shouldThrowWhenHeaderChanges() {
        assertThatThrownBy(
                        () -> PROVIDER.parseResponse("a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
