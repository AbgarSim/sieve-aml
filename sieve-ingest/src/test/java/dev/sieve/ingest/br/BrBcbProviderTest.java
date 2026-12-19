package dev.sieve.ingest.br;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class BrBcbProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    private static byte[] sample(String name) throws IOException {
        try (InputStream in = BrBcbProviderTest.class.getResourceAsStream("/" + name)) {
            assertThat(in).as(name).isNotNull();
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> disqualified(LocalDate today) throws Exception {
        return BrBcbProvider.parseJson(
                sample("br_bcb_qgi_sample.json"), BrBcbProvider.DISQUALIFIED, today);
    }

    @Test
    void shouldReadOneRecordPerPersonWhenRowsAreConsolidated() throws Exception {
        List<SanctionedEntity> entities = disqualified(TODAY);

        assertThat(entities).hasSize(9);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsOnlyOnce("BENEDITO IVO LODO FILHO")
                .contains("AUGUSTO CÉSAR FALCÃO DE QUEIROZ");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.BR_BCB_DISQUALIFIED);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.id()).startsWith("br-bcb-qgi-");
                            assertThat(e.identifiers()).isEmpty();
                        });
    }

    @Test
    void shouldDescribeTheCombinedCaseWhenPenaltiesWereMerged() throws Exception {
        SanctionedEntity benedito =
                disqualified(TODAY).stream()
                        .filter(e -> e.primaryName().fullName().startsWith("BENEDITO"))
                        .findFirst()
                        .orElseThrow();

        assertThat(benedito.remarks())
                .isEqualTo(
                        "BCB case (PAS) 57852, 58130: INABILITAÇÃO, 20 years from 2018-05-08,"
                                + " in force until 2038-05-08");
        assertThat(benedito.listedDate())
                .isEqualTo(LocalDate.of(2018, 5, 8).atStartOfDay(ZoneOffset.UTC).toInstant());
        assertThat(benedito.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("BCB-INABILITACAO"));
    }

    @Test
    void shouldKeepFractionalTermsWhenTheTermIsNotWholeYears() throws Exception {
        SanctionedEntity alvaro =
                disqualified(TODAY).stream()
                        .filter(e -> e.primaryName().fullName().startsWith("ALVARO"))
                        .findFirst()
                        .orElseThrow();

        assertThat(alvaro.remarks())
                .isEqualTo(
                        "BCB case (PAS) 240690: INABILITAÇÃO, 3.5 years from 2025-11-19,"
                                + " in force until 2029-05-19");
    }

    @Test
    void shouldDropBarsWhenTheirEndDateHasPassed() throws Exception {
        List<SanctionedEntity> entities = disqualified(LocalDate.of(2027, 8, 5));

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain(
                        "ADELAR FERREIRA ORTIZ",
                        "AUGUSTO CÉSAR FALCÃO DE QUEIROZ",
                        "MARCOS FRITZ HENNE")
                .contains("ADALBERTO SAVIOLI");
        assertThat(entities).hasSize(6);
    }

    @Test
    void shouldGiveTheSameIdsWhenReadAgain() throws Exception {
        assertThat(disqualified(TODAY))
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates()
                .containsExactlyElementsOf(
                        disqualified(TODAY).stream().map(SanctionedEntity::id).toList());
    }

    @Test
    void shouldReadTheResponseThroughTheProvider() throws Exception {
        BrBcbProvider provider =
                BrBcbProvider.disqualified(
                        URI.create("http://localhost"),
                        HttpClient.newHttpClient(),
                        Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));

        assertThat(provider.parseResponse(sample("br_bcb_qgi_sample.json"))).hasSize(9);
        assertThat(provider.metadata().sourceUri().toString())
                .isEqualTo("http://localhost/QuadroGeralInabilitados?$format=json");
    }

    @Test
    void shouldFailWhenTheResponseHasNoValueArray() {
        assertThatThrownBy(
                        () ->
                                BrBcbProvider.parseJson(
                                        "{\"error\":1}".getBytes(StandardCharsets.UTF_8),
                                        BrBcbProvider.DISQUALIFIED,
                                        TODAY))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldReadTheAuditorsRegisterWhenTheDocumentColumnIsCpfOrCnpj() throws Exception {
        List<SanctionedEntity> entities =
                BrBcbProvider.parseJson(
                        sample("br_bcb_qgp_sample.json"), BrBcbProvider.PROHIBITED, TODAY);

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("CARLOS ALBERTO BORGES BASTOS", "HERMENEGILDO JOAO VANONI");
        SanctionedEntity carlos = entities.get(0);
        assertThat(carlos.id()).startsWith("br-bcb-qgp-");
        assertThat(carlos.listSource()).isEqualTo(ListSource.BR_BCB_PROHIBITED);
        assertThat(carlos.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(carlos.remarks())
                .isEqualTo(
                        "BCB case (PAS) 133259: PROIBIÇÃO PARA ATUAR, 6 years from 2022-07-27,"
                                + " in force until 2028-07-27");
        assertThat(carlos.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("BCB-PROIBICAO"));
    }

    @Test
    void shouldTypeFirmsByCnpjWhenTheRegisterGivesOne() throws Exception {
        String json =
                "{\"value\":[{\"PAS\":\"1\",\"Nome\":\"EXEMPLO AUDITORES LTDA\","
                        + "\"CPF_CNPJ\":\"11.222.333/0001-81\",\"Penalidade\":\"PROIBIÇÃO PARA ATUAR\","
                        + "\"Prazo_em_anos\":2.00,\"Inicio_do_cumprimento\":\"2026-01-01\","
                        + "\"Prazo_final_penalidade\":\"2028-01-01\"}]}";

        SanctionedEntity firm =
                BrBcbProvider.parseJson(
                                json.getBytes(StandardCharsets.UTF_8),
                                BrBcbProvider.PROHIBITED,
                                TODAY)
                        .get(0);

        assertThat(firm.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(firm.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.value()).isEqualTo("11222333000181");
                            assertThat(id.remarks()).isEqualTo("CNPJ");
                        });
    }
}
