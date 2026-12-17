package dev.sieve.ingest.br;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class BrCnepProviderTest {

    private static final String CSV =
            "\"CADASTRO\";\"CÓDIGO DA SANÇÃO\";\"TIPO DE PESSOA\";\"CPF OU CNPJ DO SANCIONADO\";"
                    + "\"NOME DO SANCIONADO\";\"NOME INFORMADO PELO ÓRGÃO SANCIONADOR\";"
                    + "\"RAZÃO SOCIAL - CADASTRO RECEITA\";\"NOME FANTASIA - CADASTRO RECEITA\";"
                    + "\"NÚMERO DO PROCESSO\";\"CATEGORIA DA SANÇÃO\";\"VALOR DA MULTA\";"
                    + "\"DATA INÍCIO SANÇÃO\";\"DATA FINAL SANÇÃO\";\"DATA PUBLICAÇÃO\";"
                    + "\"ÓRGÃO SANCIONADOR\";\"UF ÓRGÃO SANCIONADOR\";\"FUNDAMENTAÇÃO LEGAL\"\n"
                    + "\"CNEP\";\"501\";\"J\";\"11.222.333/0001-44\";\"EXEMPLO ENGENHARIA S.A.\";"
                    + "\"EXEMPLO ENGENHARIA\";\"EXEMPLO ENGENHARIA S.A.\";\"\";\"00190.1/2023\";"
                    + "\"Multa - Lei Anticorrupção\";\"1.250.000,00\";\"03/03/2024\";\"\";"
                    + "\"04/03/2024\";\"Controladoria-Geral da União\";\"DF\";"
                    + "\"Lei 12.846/2013, art. 6º, I\"\n"
                    + "\"CNEP\";\"502\";\"J\";\"55.666.777/0001-88\";\"ENCERRADA LTDA\";\"\";\"\";"
                    + "\"\";\"00190.2/2019\";\"Publicação extraordinária\";\"0,00\";\"01/01/2019\";"
                    + "\"01/01/2020\";\"02/01/2019\";\"Controladoria-Geral da União\";\"DF\";"
                    + "\"Lei 12.846/2013, art. 6º, II\"\n";

    @Test
    void shouldReadTheZippedFileAsCnep() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("20261217_CNEP.csv"));
            zip.write(CSV.getBytes(StandardCharsets.ISO_8859_1));
            zip.closeEntry();
        }
        BrCnepProvider provider =
                new BrCnepProvider(
                        URI.create("http://localhost/cnep"),
                        HttpClient.newHttpClient(),
                        Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC));

        List<SanctionedEntity> entities = provider.parseResponse(bytes.toByteArray());

        assertThat(provider.source()).isEqualTo(ListSource.BR_CNEP);
        assertThat(entities).singleElement();
        SanctionedEntity company = entities.get(0);
        assertThat(company.id()).isEqualTo("br-cnep-11222333000144");
        assertThat(company.listSource()).isEqualTo(ListSource.BR_CNEP);
        assertThat(company.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(company.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(company.programs())
                .singleElement()
                .satisfies(
                        p -> {
                            assertThat(p.code()).isEqualTo("CNEP");
                            assertThat(p.source()).isEqualTo(ListSource.BR_CNEP);
                        });
        assertThat(company.remarks()).contains("fine R$ 1.250.000,00").contains("Lei 12.846/2013");
    }
}
