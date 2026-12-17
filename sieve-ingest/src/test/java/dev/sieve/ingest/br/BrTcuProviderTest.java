package dev.sieve.ingest.br;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class BrTcuProviderTest {

    // Rows as the TCU export serves them (sample taken from the real file, 2026-12-17).
    private static final String CSV =
            "sep=|\r\n"
                    + "Nome|CPF/CNPJ|UF|Município|Processo|Link do processo|Acórdão|Data do acórdão"
                    + "|Link dos acórdãos|Trânsito em julgado|Data final da sanção|\r\n"
                    + "ADRIANY R RODRIGUES|30.139.983/0001-02|PI|TERESINA|011.773/2022-7"
                    + "|https://conecta-tcu.apps.tcu.gov.br/tvp/71321954|2180/2023-PL|25/10/2023"
                    + "|https://contas.tcu.gov.br/x|01/02/2025|01/02/2028\r\n"
                    + "ALB ENGENHARIA E SERVIÇOS EIRELI - EPP|04.268.324/0001-66|PB|JOAO PESSOA"
                    + "|005.959/2015-2|https://conecta-tcu.apps.tcu.gov.br/tvp/52727550|2216/2018-PL"
                    + "|19/09/2018|https://contas.tcu.gov.br/y|17/08/2023|17/08/2028\r\n"
                    + "ALB ENGENHARIA E SERVIÇOS EIRELI - EPP|04.268.324/0001-66|PB|JOAO PESSOA"
                    + "|007.000/2019-1|https://conecta-tcu.apps.tcu.gov.br/tvp/1|100/2020-PL"
                    + "|10/01/2020|https://contas.tcu.gov.br/z|10/02/2021|10/02/2026\r\n"
                    + "JOSE EXEMPLO|123.456.789-09|MA|SAO LUIS|001.431/2022-6"
                    + "|https://conecta-tcu.apps.tcu.gov.br/tvp/2|1682/2023-PL|16/08/2023"
                    + "|https://contas.tcu.gov.br/w|21/03/2026|21/03/2031\r\n"
                    + "ENCERRADA LTDA|11.111.111/0001-11|DF|BRASILIA|010.000/2010-0"
                    + "|https://conecta-tcu.apps.tcu.gov.br/tvp/3|1/2011-PL|01/01/2011"
                    + "|https://contas.tcu.gov.br/v|01/01/2012|01/01/2017\r\n";

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    @Test
    void shouldJoinCasesOfOneFirmAndDropEndedBans() throws Exception {
        List<SanctionedEntity> entities =
                BrTcuProvider.parseCsv(CSV, BrTcuProvider.INIDONEOS, TODAY);

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ADRIANY R RODRIGUES",
                        "ALB ENGENHARIA E SERVIÇOS EIRELI - EPP",
                        "JOSE EXEMPLO");
        SanctionedEntity alb = entities.get(1);
        assertThat(alb.id()).isEqualTo("br-tcu-inidoneo-04268324000166");
        assertThat(alb.listSource()).isEqualTo(ListSource.BR_TCU_INIDONEOS);
        assertThat(alb.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(alb.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(alb.remarks()).contains("005.959/2015-2").doesNotContain("007.000/2019-1");
        assertThat(alb.addresses())
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.city()).isEqualTo("JOAO PESSOA");
                            assertThat(a.stateOrProvince()).isEqualTo("PB");
                            assertThat(a.country()).isEqualTo("BR");
                        });
        assertThat(alb.listedDate())
                .isEqualTo(LocalDate.of(2018, 9, 19).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    @Test
    void shouldTypePeopleByCpf() throws Exception {
        SanctionedEntity person =
                BrTcuProvider.parseCsv(CSV, BrTcuProvider.INIDONEOS, TODAY).get(2);

        assertThat(person.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(person.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.TAX_ID);
                            assertThat(id.value()).isEqualTo("12345678909");
                            assertThat(id.remarks()).isEqualTo("CPF");
                        });
    }

    @Test
    void shouldReadTheLatin1Export() throws Exception {
        BrTcuProvider provider =
                BrTcuProvider.inidoneos(
                        URI.create("http://localhost"),
                        HttpClient.newHttpClient(),
                        Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC));

        List<SanctionedEntity> entities =
                provider.parseResponse(CSV.getBytes(StandardCharsets.ISO_8859_1));

        assertThat(entities).hasSize(3);
        assertThat(entities.get(1).primaryName().fullName()).contains("SERVIÇOS");
    }

    @Test
    void shouldReadTheDisqualifiedFromOfficeList() throws Exception {
        String csv =
                "sep=|\r\n"
                        + "Nome|CPF|UF|Município|Processo|Link do processo|Acórdão|Data do acórdão"
                        + "|Link dos acórdãos|Trânsito em julgado|Data final da sanção|\r\n"
                        + "ADAIR SAAR|689.233.927-15|SP|DIADEMA|000.288/2025-0"
                        + "|https://conecta-tcu.apps.tcu.gov.br/tvp/77427919|1792/2026-PL|08/07/2026"
                        + "|https://contas.tcu.gov.br/x|27/08/2026|27/08/2031\r\n";

        List<SanctionedEntity> people =
                BrTcuProvider.parseCsv(csv, BrTcuProvider.INABILITADOS, TODAY);

        assertThat(people).singleElement();
        SanctionedEntity person = people.get(0);
        assertThat(person.id()).isEqualTo("br-tcu-inabilitado-68923392715");
        assertThat(person.listSource()).isEqualTo(ListSource.BR_TCU_INABILITADOS);
        assertThat(person.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(person.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("TCU-INABILITADO"));
    }

    @Test
    void shouldRejectAnUnexpectedHeader() {
        assertThatThrownBy(
                        () ->
                                BrTcuProvider.parseCsv(
                                        "sep=|\nA|B\n1|2\n", BrTcuProvider.INIDONEOS, TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
