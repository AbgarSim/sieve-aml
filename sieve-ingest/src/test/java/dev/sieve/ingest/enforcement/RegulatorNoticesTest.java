package dev.sieve.ingest.enforcement;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegulatorNoticesTest {

    @Test
    void shouldReadOfacRecentActionsOncePerDay() {
        String html =
                """
                <div class="views-row"><a href="/recent-actions/20261209">Russia-related Designations;\
                 Counter Terrorism Designation Removal</a><span>12/09/2026</span></div>
                <div class="views-row"><a href="/recent-actions/20261209">Russia-related Designations;\
                 Counter Terrorism Designation Removal</a></div>
                <div class="views-row"><a href="https://ofac.treasury.gov/recent-actions/20261205">\
                Publication of Iran-related <em>General License</em></a></div>
                <a href="/recent-actions">Recent Actions</a>
                """;

        List<RegulatorNotices.Notice> notices = RegulatorNotices.parseOfac(html);

        assertThat(notices).hasSize(2);
        assertThat(notices.get(0).date()).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(notices.get(0).url())
                .isEqualTo("https://ofac.treasury.gov/recent-actions/20261209");
        assertThat(notices.get(0).targets()).contains("RU");
        assertThat(notices.get(1).title()).isEqualTo("Publication of Iran-related General License");
        assertThat(notices.get(1).targets()).contains("IR");
    }

    @Test
    void shouldReadFincenAdvisoryTable() {
        String html =
                """
                <table><thead><tr><th>Title</th><th>Date</th><th>Description</th></tr></thead>
                <tbody>
                <tr><td><a href="/system/files/advisory/2026-11-20/FinCEN-Advisory-DPRK.pdf">FIN-2026-A004</a></td>
                <td>11/20/2026</td><td>Advisory on North Korean IT worker schemes</td></tr>
                <tr><td>no link</td><td>11/01/2026</td><td>skipped</td></tr>
                </tbody></table>
                """;

        List<RegulatorNotices.Notice> notices = RegulatorNotices.parseFincen(html);

        assertThat(notices).hasSize(1);
        RegulatorNotices.Notice n = notices.get(0);
        assertThat(n.date()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(n.title())
                .isEqualTo("FIN-2026-A004: Advisory on North Korean IT worker schemes");
        assertThat(n.url()).startsWith("https://www.fincen.gov/system/files/advisory/");
        assertThat(n.targets()).contains("KP");
    }

    @Test
    void shouldReadOfsiNoticesFromGovUkSearch() throws Exception {
        String json =
                """
                {"results":[
                 {"title":"Financial Sanctions Notice: Russia","link":"/government/publications/financial-sanctions-notice-russia",
                  "public_timestamp":"2026-12-08T09:30:00.000+00:00","content_store_document_type":"notice"},
                 {"title":"","link":"/x","public_timestamp":"2026-12-08T09:30:00Z"}
                ]}
                """;

        List<RegulatorNotices.Notice> notices = RegulatorNotices.parseOfsi(json);

        assertThat(notices).hasSize(1);
        assertThat(notices.get(0).date()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(notices.get(0).url())
                .isEqualTo(
                        "https://www.gov.uk/government/publications/financial-sanctions-notice-russia");
        assertThat(notices.get(0).kind()).isEqualTo("notice");
        assertThat(notices.get(0).targets()).contains("RU");
    }

    @Test
    void shouldReportAFailedPublisherAndKeepTheOthers() {
        EnforcementFeed.Fetcher fetcher =
                uri -> {
                    if (uri.equals(RegulatorNotices.FINCEN)) {
                        throw new java.io.IOException("HTTP 403");
                    }
                    String body =
                            uri.equals(RegulatorNotices.OFSI)
                                    ? "{\"results\":[]}"
                                    : "<a href=\"/recent-actions/20261201\">Cyber-related Designations</a>";
                    return body.getBytes(StandardCharsets.UTF_8);
                };

        List<RegulatorNotices.SourceResult> results = RegulatorNotices.fetch(fetcher);

        assertThat(results)
                .extracting(RegulatorNotices.SourceResult::source)
                .containsExactly("OFAC", "FINCEN", "OFSI");
        assertThat(results.get(0).notices()).hasSize(1);
        assertThat(results.get(1).error()).hasValue("HTTP 403");
        assertThat(results.get(2).error()).hasValue("no notices found");
    }
}
