package dev.sieve.ingest.lucolleges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LuMayorsAldermenProviderTest {

    // Twelve rows of the real file (uploaded 2026-10-14, read 2026-12-20), kept in its
    // Windows-1252 encoding: the communes of Beaufort and Bech and one Esch-sur-Alzette member.
    private static byte[] resource(String name) throws IOException {
        try (InputStream in = LuMayorsAldermenProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return LuMayorsAldermenProvider.parse(
                LuMayorsAldermenProvider.decode(resource("/lu_mayors_aldermen_sample.csv")));
    }

    @Test
    void shouldReadOneRecordPerPersonAndCommuneWhenRowsRepeat() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Jean-Luc Nosbusch",
                        "Bruno Domingues Grilo",
                        "Lynn Mossong",
                        "Max Pesch",
                        "Jill Goeres",
                        "Norbert Classen",
                        "Jeanne Wintersdorf",
                        "Nathalie Wohlfart",
                        "Christian Weis");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).startsWith("lu-col-"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldDecodeWindows1252AndMapTheMandateWhenItRuns() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().givenName()).isEqualTo("Bruno");
        assertThat(m.primaryName().familyName()).isEqualTo("Domingues Grilo");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the communal college of Beaufort (Luxembourg): Alderman"
                                + " (échevin) of Beaufort since 2023-10-23");
    }

    @Test
    void shouldListEveryMandateWhenThePersonHeldSeveral() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(8).remarks())
                .isEqualTo(
                        "Member of the communal college of Esch-sur-Alzette (Luxembourg): Mayor"
                                + " (bourgmestre) of Esch-sur-Alzette since 2023-12-07; Mayor"
                                + " (bourgmestre) of Esch-sur-Alzette from 2023-11-17 to"
                                + " 2023-12-06; Alderman (échevin) of Esch-sur-Alzette from"
                                + " 2023-07-13 to 2023-11-16");
        assertThat(entities.get(4).remarks()).endsWith("from 2023-07-04 to 2026-02-05");
        assertThat(entities.get(4).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldPickTheCsvFileWhenTheDatasetPageLinksSeveralFormats() throws IOException {
        String page = new String(resource("/lu_mayors_aldermen_page.html"), StandardCharsets.UTF_8);

        assertThat(LuMayorsAldermenProvider.csvLink(page))
                .isEqualTo(
                        "https://download.data.public.lu/resources/college-des-bourgmestre-et-"
                                + "echevins-depuis-les-elections-communales-2023/20261014-085908/"
                                + "collegeechevinal-periode2023-2029.csv");
        assertThat(LuMayorsAldermenProvider.csvLink("<html></html>")).isNull();
    }

    @Test
    void shouldFailWhenTheHeaderIsMissing() {
        assertThatThrownBy(() -> LuMayorsAldermenProvider.parse("NAME,COMMUNE\nA,B\n"))
                .isInstanceOf(ListIngestionException.class);
    }
}
