package dev.sieve.ingest.ch;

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

class ChFinmaRulingsProviderTest {

    private static final ChFinmaRulingsProvider PROVIDER =
            new ChFinmaRulingsProvider(
                    URI.create("http://localhost/search"), HttpClient.newHttpClient());

    // Nine of the 19 entries of the real search answer (read 2026-12-20).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ChFinmaRulingsProviderTest.class.getResourceAsStream(
                        "/ch_finma_rulings_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryEntryWhenTheAnswerHasRulings() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Marco Piero Garzetti",
                        "Mathieu Parreaux",
                        "Hodan Parreaux",
                        "François Thiébaud",
                        "Laurin Fäh",
                        "Giorgio Alessio Keller",
                        "Dadvan Ismat Yousuf Yousuf",
                        "Walter Hans-Uwe Gebhardt",
                        "Cem Yilmaz");
    }

    @Test
    void shouldMapTheRulingWhenTheEntryIsComplete() throws Exception {
        SanctionedEntity e = sample().get(8);

        assertThat(e.id()).isEqualTo("ch-finma-ruling-10d434e4-9abe-45fb-83eb-51e337716649");
        assertThat(e.listSource()).isEqualTo(ListSource.CH_FINMA_RULINGS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2018-03-22T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Ruling dated 2018-03-22")
                .contains(
                        "https://www.finma.ch/en/enforcement/enforcement-tools/"
                                + "publication-of-final-rulings/cem-yilmaz/");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
    }

    @Test
    void shouldTypeAnOrganisationWhenTheNameEndsInACompanyForm() throws Exception {
        String answer =
                "{\"Items\":[{\"Id\":\"{2C0EDD6C-B6A1-41AD-A4F6-2371A793AC55}\","
                        + "\"Title\":\"Example Finance AG\",\"Date\":\"01.05.2026\"}]}";

        List<SanctionedEntity> entities =
                PROVIDER.parseResponse(answer.getBytes(StandardCharsets.UTF_8));

        assertThat(entities.get(0).entityType()).isEqualTo(EntityType.ORGANIZATION);
    }

    @Test
    void shouldFailWhenTheAnswerIsEmpty() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"Items\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
