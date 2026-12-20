package dev.sieve.ingest.usori;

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
import java.util.List;
import org.junit.jupiter.api.Test;

class UsOriAdminActionsProviderTest {

    private static final UsOriAdminActionsProvider PROVIDER =
            new UsOriAdminActionsProvider(
                    URI.create("http://localhost/ORI_PHS_alert.html"), HttpClient.newHttpClient());

    // Seven of the 28 rows of the ORI report as read on 2026-12-20, with the page's head trimmed.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsOriAdminActionsProviderTest.class.getResourceAsStream("/us_ori_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryPersonWhenReportIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Daniel Andrade",
                        "William M Armstead",
                        "Arunoday K. Bhan",
                        "Gian-Stefano Brigidi",
                        "Alice C. Chang",
                        "Ariel Fernandez",
                        "Sarah Elizabeth Martin");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.US_ORI_ADMIN_ACTIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).startsWith("us-ori-");
                        });
    }

    @Test
    void shouldDescribeActionsWhenDatesAndCheckMarksAreGiven() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.primaryName().givenName()).isEqualTo("William");
        assertThat(e.primaryName().middleName()).isEqualTo("M");
        assertThat(e.primaryName().familyName()).isEqualTo("Armstead");
        assertThat(e.remarks())
                .isEqualTo(
                        "PHS administrative actions for research misconduct: debarment until"
                                + " 06/18/2030; no PHS advisory service until 06/18/2030;"
                                + " retraction of articles requested; correction of articles"
                                + " requested; case summary:"
                                + " https://ori.hhs.gov/content/case-summary-armstead-william-m");
    }

    @Test
    void shouldKeepLifetimeActionsAndMemoWhenListed() throws Exception {
        SanctionedEntity e = sample().get(5);
        assertThat(e.remarks())
                .contains("debarment for life; no PHS advisory service for life")
                .contains(
                        "Debarment: 15 years beginning on 03/25/2026 and ending on 03/24/2041 No"
                                + " PHS Advisory Service");
        assertThat(sample().get(0).remarks()).doesNotContain("debarment");
    }

    @Test
    void shouldFailWhenPageHasNoReportTable() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><table><tr><td>x</td></tr></table></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
