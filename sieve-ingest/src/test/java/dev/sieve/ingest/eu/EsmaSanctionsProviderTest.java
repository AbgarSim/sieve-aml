package dev.sieve.ingest.eu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EsmaSanctionsProviderTest {

    // Shaped like the register's Solr answer (fields as served on 2026-12-17).
    private static final String JSON =
            """
            {"response":{"numFound":4,"docs":[
              {"id":"sn13992","entity_type":"sn","sn_entityEsmaID":2804,
               "sn_entityName":"<a href='details?core=esma_registers_upreg&docId=ae2804'>BNY MELLON FUND MANAGEMENT (LUXEMBOURG) S.A.</a>",
               "sn_sanctionLegalFrameworkName":"UCITS","sn_date":"2025-04-01T00:00:00Z",
               "sn_dateStr":"01/04/2025","sn_countryName":"LUXEMBOURG",
               "sn_ncaCodeFullName":"Commission de Surveillance du Secteur Financier (CSSF)",
               "sn_natureFullName":"Administrative sanction and measure",
               "sn_text":"Original text","sn_translatedText":"On 1 April 2025, the CSSF imposed an administrative fine of 207,310 euros."},
              {"id":"sn13424","entity_type":"sn",
               "sn_entityName":"The Governor and Company of the Bank of Ireland",
               "sn_otherEntityName":"Bank of Ireland","sn_otherEntityLEI":"Q2GQA2KF6XJ24W42G291",
               "sn_sanctionLegalFrameworkName":"MiFID","sn_date":"2020-07-27T00:00:00Z",
               "sn_dateStr":"27/07/2020","sn_countryName":"IRELAND",
               "sn_ncaCodeFullName":"Central Bank of Ireland (CBI)",
               "sn_natureFullName":"Administrative sanction and measure",
               "sn_text":"The Governor and Company of the Bank of Ireland fined EUR 1,660,000."},
              {"id":"sn9999","entity_type":"sn",
               "sn_entityName":"The Governor and Company of the Bank of Ireland",
               "sn_otherEntityLEI":"Q2GQA2KF6XJ24W42G291",
               "sn_sanctionLegalFrameworkName":"MAR","sn_date":"2018-03-01T00:00:00Z",
               "sn_dateStr":"01/03/2018","sn_countryName":"IRELAND",
               "sn_ncaCodeFullName":"Central Bank of Ireland (CBI)",
               "sn_natureFullName":"Administrative sanction and measure"},
              {"id":"lastModification","entity_type":"lastModification"}
            ]}}
            """;

    @Test
    void shouldJoinSanctionsOfOneFirmByLei() throws Exception {
        List<SanctionedEntity> entities = provider().parseResponse(bytes(JSON));

        assertThat(entities).hasSize(2);
        SanctionedEntity bank = entities.get(1);
        assertThat(bank.id()).isEqualTo("esma-sn-q2gqa2kf6xj24w42g291");
        assertThat(bank.listSource()).isEqualTo(ListSource.EU_ESMA_SANCTIONS);
        assertThat(bank.primaryName().fullName())
                .isEqualTo("The Governor and Company of the Bank of Ireland");
        assertThat(bank.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bank of Ireland");
        assertThat(bank.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.LEI);
                            assertThat(id.value()).isEqualTo("Q2GQA2KF6XJ24W42G291");
                        });
        assertThat(bank.programs()).hasSize(2);
        assertThat(bank.topics()).containsExactly(RiskTopic.REGULATORY);
        assertThat(bank.listedDate()).isEqualTo(Instant.parse("2018-03-01T00:00:00Z"));
        assertThat(bank.remarks()).contains("27/07/2020").contains("1,660,000");
    }

    @Test
    void shouldStripTheLinkAndPreferTheTranslation() throws Exception {
        SanctionedEntity fund = provider().parseResponse(bytes(JSON)).get(0);

        assertThat(fund.primaryName().fullName())
                .isEqualTo("BNY MELLON FUND MANAGEMENT (LUXEMBOURG) S.A.");
        assertThat(fund.id()).startsWith("esma-sn-n");
        assertThat(fund.remarks()).contains("207,310 euros").doesNotContain("Original text");
        assertThat(fund.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.country()).isEqualTo("LUXEMBOURG"));
    }

    @Test
    void shouldRejectAnEmptyAnswer() {
        assertThatThrownBy(() -> provider().parseResponse(bytes("{\"response\":{\"docs\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }

    private static EsmaSanctionsProvider provider() {
        return new EsmaSanctionsProvider(
                URI.create("http://localhost/esma"), HttpClient.newHttpClient());
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
