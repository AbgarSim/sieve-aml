package dev.sieve.ingest.casenate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CaSenateProviderTest {

    // The filter and table of the senators list read on 2026-12-19, trimmed to 8 of its 92 rows
    // (one or more of each affiliation); the script after the table left out.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] html;
        try (InputStream in =
                CaSenateProviderTest.class.getResourceAsStream("/ca_senate_sample.html")) {
            html = in.readAllBytes();
        }
        entities = provider().parseResponse(html);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static CaSenateProvider provider() {
        return new CaSenateProvider(
                URI.create("http://localhost/umbraco/surface/SenatorsAjax/GetSenators"),
                HttpClient.newHttpClient());
    }

    @Test
    void shouldReadEverySenatorGivenNameFirst() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Charles S. Adler",
                        "Dawn Anderson",
                        "Dawn Arnold",
                        "David M. Arnot",
                        "Salma Ataullahjan",
                        "Réjean Aucoin",
                        "Patrick Brazeau",
                        "Pat Duncan");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("CA");
                        });
    }

    @Test
    void shouldUseThePageSlugForIdAndLink() {
        SanctionedEntity senator = byName.get("Réjean Aucoin");
        assertThat(senator.id()).isEqualTo("ca-sen-aucoin-rejean");
        assertThat(senator.links().get(0).url())
                .isEqualTo("https://sencanada.ca/en/senators/aucoin-rejean/");
        assertThat(senator.primaryName().familyName()).isEqualTo("Aucoin");
        assertThat(senator.primaryName().givenName()).isEqualTo("Réjean");
    }

    @Test
    void shouldNameTheAffiliationAndDescribeTheAppointment() {
        assertThat(byName.get("Charles S. Adler").remarks())
                .isEqualTo(
                        "Senator (Canada); affiliation: Canadian Senators Group (CSG); province or"
                                + " territory: Manitoba; appointed 2024-08-16 on the advice of"
                                + " Trudeau, Justin (Lib.); retirement date 2029-08-25");
        assertThat(byName.get("Pat Duncan").remarks())
                .contains("affiliation: Government Representative’s Office (GRO)");
        assertThat(byName.get("Dawn Arnold").remarks())
                .contains("affiliation: Senate Centrist Coalition;");
        assertThat(byName.get("Patrick Brazeau").remarks())
                .contains("affiliation: Non-affiliated;");
    }

    @Test
    void shouldReadTheGenderTheListMarks() {
        assertThat(byName.get("Dawn Anderson").gender()).isEqualTo(Gender.FEMALE);
        assertThat(byName.get("David M. Arnot").gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldFailWhenTheListHasNoSenators() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "<table><tr><th>Name</th></tr></table>"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no senators");
    }
}
