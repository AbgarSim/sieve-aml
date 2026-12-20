package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsStateSeniorOfficialsProviderTest {

    private static final UsStateSeniorOfficialsProvider PROVIDER =
            new UsStateSeniorOfficialsProvider(
                    URI.create("http://localhost/biographies-list/"), HttpClient.newHttpClient());

    // Nine of the 236 people in the collection as read on 2026-12-20 (items from several pages,
    // photos replaced by the placeholder), with the first page's real pagination block.
    private static String html() throws Exception {
        try (InputStream in =
                UsStateSeniorOfficialsProviderTest.class.getResourceAsStream(
                        "/us_state_bios_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(html().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReadEveryPersonWhenPageIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Nick Adams",
                        "Geoff Anisman",
                        "Sarah Arkin",
                        "Harveen Bergquist",
                        "Paloma Chacón",
                        "Jason S. Evans",
                        "R. William Green",
                        "Daniel Joseph Holler Sr.",
                        "Yehuda Kaploun");
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_STATE_SENIOR_OFFICIALS);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("US");
                        });
    }

    @Test
    void shouldJoinPositionAndBureauWhenBothAreListed() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.id()).isEqualTo("us-state-bio-geoff-anisman");
        assertThat(e.primaryName().givenName()).isEqualTo("Geoff");
        assertThat(e.primaryName().familyName()).isEqualTo("Anisman");
        assertThat(e.remarks())
                .isEqualTo(
                        "Deputy Assistant Secretary for Preservation and Global Platforms, Bureau"
                                + " of Educational and Cultural Affairs");
        assertThat(e.links().get(0).url())
                .isEqualTo("https://www.state.gov/biographies/geoff-anisman/");
        assertThat(sample().get(5).remarks()).isEqualTo("Under Secretary (M)");
    }

    @Test
    void shouldMoveHonorificsAndSuffixesOutOfGivenNameWhenListed() throws Exception {
        List<SanctionedEntity> all = sample();
        NameInfo bergquist = all.get(3).primaryName();
        assertThat(bergquist.title()).isEqualTo("Dr.");
        assertThat(bergquist.givenName()).isEqualTo("Harveen");
        NameInfo kaploun = all.get(8).primaryName();
        assertThat(kaploun.title()).isEqualTo("Ambassador Rabbi");
        assertThat(kaploun.givenName()).isEqualTo("Yehuda");
        NameInfo holler = all.get(7).primaryName();
        assertThat(holler.givenName()).isEqualTo("Daniel Joseph");
        assertThat(holler.familyName()).isEqualTo("Holler");
    }

    @Test
    void shouldFindLastPageWhenPaginationIsShown() throws Exception {
        assertThat(UsStateSeniorOfficialsProvider.lastPage(html())).isEqualTo(24);
        assertThat(UsStateSeniorOfficialsProvider.lastPage("<html></html>")).isEqualTo(1);
    }

    @Test
    void shouldFailWhenPageHasNoPeople() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
