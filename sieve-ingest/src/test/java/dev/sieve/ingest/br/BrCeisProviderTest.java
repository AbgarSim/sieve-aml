package dev.sieve.ingest.br;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class BrCeisProviderTest {

    private static final String HEADER =
            "\"CADASTRO\";\"CÓDIGO DA SANÇÃO\";\"TIPO DE PESSOA\";\"CPF OU CNPJ DO SANCIONADO\";"
                    + "\"NOME DO SANCIONADO\";\"NOME INFORMADO PELO ÓRGÃO SANCIONADOR\";"
                    + "\"RAZÃO SOCIAL - CADASTRO RECEITA\";\"NOME FANTASIA - CADASTRO RECEITA\";"
                    + "\"NÚMERO DO PROCESSO\";\"CATEGORIA DA SANÇÃO\";\"DATA INÍCIO SANÇÃO\";"
                    + "\"DATA FINAL SANÇÃO\";\"DATA PUBLICAÇÃO\";\"PUBLICAÇÃO\";"
                    + "\"DETALHAMENTO DO MEIO DE PUBLICAÇÃO\";\"DATA DO TRÂNSITO EM JULGADO\";"
                    + "\"ABRAGÊNCIA DA SANÇÃO\";\"ÓRGÃO SANCIONADOR\";\"UF ÓRGÃO SANCIONADOR\";"
                    + "\"ESFERA ÓRGÃO SANCIONADOR\";\"FUNDAMENTAÇÃO LEGAL\";"
                    + "\"DATA ORIGEM INFORMAÇÃO\";\"ORIGEM INFORMAÇÕES\";\"OBSERVAÇÕES\"\n";

    private static final String CSV =
            HEADER
                    + row(
                            "1001",
                            "J",
                            "12.345.678/0001-90",
                            "EXEMPLO CONSTRUCOES LTDA",
                            "EXEMPLO CONSTRUÇÕES",
                            "EXEMPLO CONSTRUCOES LTDA",
                            "EXEMPLO OBRAS",
                            "Impedimento/proibição de contratar com prazo determinado",
                            "01/02/2025",
                            "01/02/2027",
                            "Prefeitura Municipal de Exemplo",
                            "Lei 14.133/2021, art. 156, III")
                    + row(
                            "1002",
                            "J",
                            "12.345.678/0001-90",
                            "EXEMPLO CONSTRUCOES LTDA",
                            "",
                            "",
                            "",
                            "Declaração de Inidoneidade sem prazo determinado",
                            "10/10/2024",
                            "",
                            "Controladoria-Geral da União",
                            "Sem Informação")
                    + row(
                            "1003",
                            "J",
                            "98.765.432/0001-10",
                            "ANTIGA COMERCIO EIRELI",
                            "",
                            "",
                            "",
                            "Suspensão",
                            "01/01/2020",
                            "01/01/2021",
                            "Ministério da Saúde",
                            "Lei 8.666/1993, art. 87, III")
                    + row(
                            "1004",
                            "F",
                            "***.456.789-**",
                            "MARIA EXEMPLO DA SILVA",
                            "",
                            "",
                            "",
                            "Proibição - Lei de Improbidade",
                            "05/05/2023",
                            "05/05/2031",
                            "Tribunal de Justiça",
                            "Lei 8.429/1992")
                    + row(
                            "1005",
                            "F",
                            "***.456.789-**",
                            "JOAO OUTRO SOUZA",
                            "",
                            "",
                            "",
                            "Proibição - Lei de Improbidade",
                            "05/05/2023",
                            "",
                            "Tribunal de Justiça",
                            "Lei 8.429/1992");

    private static String row(
            String code,
            String kind,
            String taxId,
            String name,
            String informed,
            String company,
            String trade,
            String category,
            String start,
            String end,
            String authority,
            String basis) {
        String[] cells = {
            "CEIS",
            code,
            kind,
            taxId,
            name,
            informed,
            company,
            trade,
            "123/2024",
            category,
            start,
            end,
            start,
            "Diário Oficial",
            "",
            "",
            "Todas as esferas",
            authority,
            "SP",
            "MUNICIPAL",
            basis,
            start,
            authority,
            ""
        };
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            sb.append(i == 0 ? "" : ";").append('"').append(cells[i]).append('"');
        }
        return sb.append('\n').toString();
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    @Test
    void shouldJoinTheSanctionsOfOneCompanyAndDropEndedOnes() throws Exception {
        List<SanctionedEntity> entities = BrCeisProvider.parseCsv(CSV, TODAY);

        assertThat(entities).extracting(SanctionedEntity::id).hasSize(3);
        SanctionedEntity company = entities.get(0);
        assertThat(company.id()).isEqualTo("br-ceis-12345678000190");
        assertThat(company.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(company.primaryName().fullName()).isEqualTo("EXEMPLO CONSTRUCOES LTDA");
        assertThat(company.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("EXEMPLO CONSTRUÇÕES", "EXEMPLO OBRAS");
        assertThat(company.programs()).hasSize(2);
        assertThat(company.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(company.listedDate())
                .isEqualTo(LocalDate.of(2024, 10, 10).atStartOfDay(ZoneOffset.UTC).toInstant());
        assertThat(company.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.TAX_ID);
                            assertThat(id.value()).isEqualTo("12345678000190");
                            assertThat(id.remarks()).isEqualTo("CNPJ");
                        });
        assertThat(company.remarks()).contains("Lei 14.133/2021").doesNotContain("Sem Informação");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("ANTIGA COMERCIO EIRELI");
    }

    @Test
    void shouldKeepPeopleWithTheSameMaskedCpfApart() throws Exception {
        List<SanctionedEntity> people =
                BrCeisProvider.parseCsv(CSV, TODAY).stream()
                        .filter(e -> e.entityType() == EntityType.INDIVIDUAL)
                        .toList();

        assertThat(people)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("MARIA EXEMPLO DA SILVA", "JOAO OUTRO SOUZA");
        assertThat(people).allSatisfy(p -> assertThat(p.identifiers()).isEmpty());
        assertThat(people).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldReadTheZippedLatin1File() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("20261217_CEIS.csv"));
            zip.write(CSV.getBytes(StandardCharsets.ISO_8859_1));
            zip.closeEntry();
        }
        BrCeisProvider provider =
                new BrCeisProvider(
                        URI.create("http://localhost/ceis"),
                        HttpClient.newHttpClient(),
                        Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC));

        List<SanctionedEntity> entities = provider.parseResponse(bytes.toByteArray());

        assertThat(entities).hasSize(3);
        assertThat(entities.get(0).aliases())
                .extracting(NameInfo::fullName)
                .contains("EXEMPLO CONSTRUÇÕES");
    }

    @Test
    void shouldRejectAnUnexpectedHeader() {
        assertThatThrownBy(() -> BrCeisProvider.parseCsv("\"A\";\"B\"\n\"1\";\"2\"\n", TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
