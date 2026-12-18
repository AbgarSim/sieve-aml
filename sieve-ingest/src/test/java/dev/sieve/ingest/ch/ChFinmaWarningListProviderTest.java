package dev.sieve.ingest.ch;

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
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChFinmaWarningListProviderTest {

    private static final ChFinmaWarningListProvider PROVIDER =
            new ChFinmaWarningListProvider(
                    URI.create("http://localhost/search"), HttpClient.newHttpClient());

    // Six entries of the real search answer (read 2026-12-18).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ChFinmaWarningListProviderTest.class.getResourceAsStream(
                        "/ch_finma_warning_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryEntry() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Walras Zurich Finance (Switzerland) AG",
                        "Tellidex",
                        "swiss-pwm.com",
                        "SP Trade Investment Capital Ltd.",
                        "Conciel Holding AG",
                        "GoldPro SA");
    }

    @Test
    void shouldMapEntry() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).isEqualTo("ch-finma-688a90b6-cb8b-4097-bcc2-e1c932386cf2");
        assertThat(e.listSource()).isEqualTo(ListSource.CH_FINMA_WARNING);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-12-16T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Websites: wzf-group.com")
                .contains("Not entered in commercial register")
                .contains("https://www.finma.ch/en/finma-public/warnungen/warning-list/");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldSplitNamesAndWebsites() throws Exception {
        assertThat(sample().get(1).remarks()).contains("Websites: tellidex.com, tellidex.io");
        assertThat(sample().get(1).aliases()).isEmpty();
        assertThat(sample().get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("SP Trader Fund");
    }

    @Test
    void shouldFailOnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"Items\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
