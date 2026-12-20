package dev.sieve.ingest.usdea;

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

class UsDeaFugitivesProviderTest {

    private static final UsDeaFugitivesProvider PROVIDER =
            new UsDeaFugitivesProvider(
                    URI.create("http://localhost/fugitives/all"), HttpClient.newHttpClient());

    // Seven teasers in DEA's markup as read on 2026-12-20 (five from the first page, two from the
    // last), with the first page's result summary; photo addresses and the page chrome trimmed.
    private static String html() throws Exception {
        try (InputStream in =
                UsDeaFugitivesProviderTest.class.getResourceAsStream(
                        "/us_dea_fugitives_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(html().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReadEveryFugitiveWhenPageIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Aaron Mahanaim Orozco Sandoval",
                        "Abdulkadir Yihdego",
                        "Abel Bustamante-Duran",
                        "Abraham Angulo",
                        "Abraham Villasenor Landa",
                        "Wilson D. Paez",
                        "Xuening Gao");
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.US_DEA_FUGITIVES);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                        });
    }

    @Test
    void shouldMapFugitiveWhenTeaserIsComplete() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.id()).isEqualTo("us-dea-abdulkadir-yihdego");
        assertThat(e.remarks())
                .isEqualTo("Wanted by the DEA for alleged federal violations: Money Laundering");
        assertThat(e.links().get(0).url())
                .isEqualTo("https://www.dea.gov/fugitives/abdulkadir-yihdego");
    }

    @Test
    void shouldCountPagesFromStatedTotalWhenSummaryIsShown() throws Exception {
        assertThat(UsDeaFugitivesProvider.pageCount(html())).isEqualTo(51);
        assertThat(UsDeaFugitivesProvider.pageCount("<html></html>")).isEqualTo(1);
    }

    @Test
    void shouldFailWhenPageHasNoTeasers() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
