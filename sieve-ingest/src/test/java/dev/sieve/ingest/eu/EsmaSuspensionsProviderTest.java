package dev.sieve.ingest.eu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class EsmaSuspensionsProviderTest {

    // Shaped like the register's Solr answer (fields as served on 2026-12-17).
    private static final String JSON =
            """
            {"response":{"numFound":5,"docs":[
              {"id":"1001","type_s":"parent","actionType":"Suspension","onGoing":"Yes",
               "instrumentIdentifier":"RU0009029540","instrumentFullName":"SBERBANK ORD",
               "issuerName":"Sberbank of Russia","issuer":"549300WE6TAF5EEWQS81",
               "reasonsForTheAction":"Trading ban - EU sanctions",
               "effectiveFrom":"2022-03-01T08:00:00Z","effectiveFromStr":"01/03/2022 08:00:00",
               "markets":["XETR","XFRA"],"memberStateOfNotifyingCA":"GERMANY",
               "notifyingCA":"Bundesanstalt fuer Finanzdienstleistungsaufsicht (BaFin)"},
              {"id":"1002","type_s":"parent","actionType":"Suspension","onGoing":"Yes",
               "instrumentIdentifier":"SI0021113855","instrumentFullName":"KS NALOZBE",
               "issuerName":"KS NALOZBE financne nalozbe d.d.","issuer":"na                  ",
               "reasonsForTheAction":"03. Other suspension",
               "effectiveFrom":"2025-01-10T14:58:26Z","effectiveFromStr":"10/01/2025 14:58:26",
               "markets":["XLJU"],"memberStateOfNotifyingCA":"SLOVENIA",
               "notifyingCA":"Securities Markets Agency (ATVP)"},
              {"id":"1003","type_s":"parent","actionType":"Removal","onGoing":"No",
               "instrumentIdentifier":"FR0011357664","instrumentFullName":"CGG1.25%JAN19",
               "issuerName":"CGG","issuer":"969500FCVQ5SLAAUJV59","reasonsForTheAction":"Removal",
               "effectiveFrom":"2018-01-29T00:00:00Z","markets":["XPAR"]},
              {"id":"1004","type_s":"parent","actionType":"Suspension","onGoing":"No",
               "instrumentIdentifier":"DK0060012896","issuerName":"Sparinvest",
               "issuer":"549300QI5NLSR7OIEZ92",
               "reasonsForTheAction":"3_OLD_Issuers failure to disclose periodic information on time",
               "effectiveFrom":"2018-01-08T09:45:00Z","markets":["XCSE"]},
              {"id":"otherRelatedInstrument1","type_s":"child","otherRelatedInstrument":"SI0022103210"}
            ]}}
            """;

    @Test
    void shouldKeepOngoingAndSanctionsEntriesOnly() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Sberbank of Russia", "KS NALOZBE financne nalozbe d.d.");
    }

    @Test
    void shouldMarkSanctionsBansAsSanctionLinked() throws Exception {
        SanctionedEntity sber = parse().get(0);

        assertThat(sber.id()).isEqualTo("esma-saris-549300we6taf5eewqs81");
        assertThat(sber.listSource()).isEqualTo(ListSource.EU_ESMA_SUSPENSIONS);
        assertThat(sber.topics())
                .containsExactlyInAnyOrder(RiskTopic.REGULATORY, RiskTopic.SANCTION_LINKED);
        assertThat(sber.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        tuple(IdentifierType.LEI, "549300WE6TAF5EEWQS81"),
                        tuple(IdentifierType.ISIN, "RU0009029540"));
        assertThat(sber.remarks())
                .contains("01/03/2022: Suspension of SBERBANK ORD (RU0009029540) on XETR, XFRA")
                .contains("(ongoing)");
    }

    @Test
    void shouldFallBackToTheNameWithoutAnLei() throws Exception {
        SanctionedEntity ks = parse().get(1);

        assertThat(ks.id()).startsWith("esma-saris-n");
        assertThat(ks.topics()).containsExactly(RiskTopic.REGULATORY);
        assertThat(ks.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.name()).isEqualTo("Suspension: Other suspension"));
    }

    private static List<SanctionedEntity> parse() throws Exception {
        return new EsmaSuspensionsProvider(
                        URI.create("http://localhost/saris"), HttpClient.newHttpClient())
                .parseResponse(JSON.getBytes(StandardCharsets.UTF_8));
    }
}
