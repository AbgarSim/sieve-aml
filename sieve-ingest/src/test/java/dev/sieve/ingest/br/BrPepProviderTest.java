package dev.sieve.ingest.br;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class BrPepProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static String sample() throws IOException {
        try (InputStream in = BrPepProviderTest.class.getResourceAsStream("/br/pep_sample.csv")) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void findsTheLatestMonth() {
        String html =
                "arquivos.push({\"ano\" : \"2026\", \"mes\" : \"09\", \"dia\" : \"\"});\n"
                        + "arquivos.push({\"ano\" : \"2026\", \"mes\" : \"10\", \"dia\" : \"\","
                        + " \"origem\" :  \"PEP\"});";

        assertThat(BrPepProvider.latestMonth(html)).isEqualTo("202610");
        assertThat(BrPepProvider.latestMonth("<html></html>")).isNull();
    }

    @Test
    void leavesOutPeopleWhoseGracePeriodEnded() throws IOException {
        List<SanctionedEntity> entities = BrPepProvider.parse(sample(), TODAY);

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "MARCELO ANTÔNIO CARREIRA CAVALCANTI DE ALB", "ANA MARIA DA SILVA");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mergesTheFunctionsOfOnePerson() throws IOException {
        SanctionedEntity ana = BrPepProvider.parse(sample(), TODAY).get(1);

        assertThat(ana.id()).startsWith("br-pep-");
        assertThat(ana.nationalities()).containsExactly("BR");
        assertThat(ana.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("BR-PEP-DEP", "BR-PEP-VER");
        assertThat(ana.remarks())
                .isEqualTo(
                        "DEPUTADO FEDERAL (DEP), CÂMARA DOS DEPUTADOS, from 2023-02-01; "
                                + "VEREADOR (VER), CÂMARA MUNICIPAL, from 2017-01-01 to 2022-12-31");
    }

    @Test
    void failsWhenTheColumnsChange() {
        assertThatThrownBy(() -> BrPepProvider.parse("a;b\r\n1;2\r\n", TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
