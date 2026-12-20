package dev.sieve.ingest.pkna;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PkNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PkNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/pk_national_assembly_sample.html")) {
            return PkNationalAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadAllThreeTablesWhenTheListIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "pk-na-1617",
                        "pk-na-1644",
                        "pk-na-1732",
                        "pk-na-1883",
                        "pk-na-1884",
                        "pk-na-1966");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("PK");
                        });
    }

    @Test
    void shouldNameTheConstituencyAndProvinceWhenTheSeatIsGeneral() throws Exception {
        SanctionedEntity member = sample().get(2);

        assertThat(member.primaryName().fullName()).isEqualTo("Abdul Aleem Khan");
        assertThat(member.primaryName().title()).isEqualTo("Mr.");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Pakistan for NA-117 (Lahore-I), Punjab; IPP");
    }

    @Test
    void shouldNameTheReservedSeatWhenTheMemberSitsForWomenOrNonMuslims() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("Shaista Khan");
        assertThat(entities.get(3).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Pakistan, seat reserved for women; PML (N)");
        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Sanjay Perwani");
        assertThat(entities.get(5).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Pakistan, seat reserved for non-Muslims; MQM");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> PkNationalAssemblyProvider.parse("<table></table>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
