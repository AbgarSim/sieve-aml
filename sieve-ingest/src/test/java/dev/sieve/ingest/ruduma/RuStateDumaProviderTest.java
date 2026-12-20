package dev.sieve.ingest.ruduma;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class RuStateDumaProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                RuStateDumaProviderTest.class.getResourceAsStream(
                        "/ru_duma_deputies_sample.json")) {
            return RuStateDumaProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldReadOnlyCurrentDeputiesWhenTheFileAlsoListsStaff() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ru-duma-1056083",
                        "ru-duma-1056157",
                        "ru-duma-99111776",
                        "ru-duma-1055959",
                        "ru-duma-99100829",
                        "ru-duma-99100784");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.listSource()).isEqualTo(ListSource.RU_STATE_DUMA);
                            assertThat(e.nationalities()).containsExactly("RU");
                            assertThat(e.primaryName().script()).isEqualTo(ScriptType.CYRILLIC);
                            assertThat(e.images()).isEmpty();
                        });
    }

    @Test
    void shouldSplitTheNameWhenTheFileGivesItsParts() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Абакаров Хизри Магомедович");
        assertThat(d.primaryName().givenName()).isEqualTo("Хизри");
        assertThat(d.primaryName().familyName()).isEqualTo("Абакаров");
        assertThat(d.primaryName().middleName()).isEqualTo("Магомедович");
        assertThat(d.remarks())
                .startsWith(
                        "Deputy of the State Duma of Russia (convocation 9); Депутат"
                                + " Государственной Думы избран по избирательному округу № 12")
                .contains("; faction: Фракция Всероссийской политической партии «ЕДИНАЯ РОССИЯ»")
                .contains("; region: Республика Дагестан")
                .endsWith(
                        "; posts: член комитета, Комитет Государственной Думы по молодежной"
                                + " политике");
    }

    @Test
    void shouldKeepTheOfficeWhenTheDeputyIsTheChairman() throws IOException {
        assertThat(sample().get(4).remarks())
                .contains(
                        "; Председатель Государственной Думы Федерального Собрания Российской"
                                + " Федерации");
        assertThat(sample().get(5).remarks())
                .contains(
                        "Председатель комитета, Комитет Государственной Думы по финансовому рынку");
    }

    @Test
    void shouldDropTheTrailingCommaWhenTheRegionEndsWithOne() throws IOException {
        String json =
                "{\"last_convocation\":9,\"persons\":[{\"id\":1,\"last_name\":\"Иванов\","
                        + "\"first_name\":\"Иван\",\"fraction_positions\":[{\"actual\":true,"
                        + "\"convocation\":9,\"regions_title\":\"Рязанская область, \"}]}]}";

        assertThat(RuStateDumaProvider.parse(MAPPER.readTree(json)).get(0).remarks())
                .isEqualTo(
                        "Deputy of the State Duma of Russia (convocation 9); region: Рязанская"
                                + " область");
    }

    @Test
    void shouldFailWhenNoPersonSitsInTheCurrentConvocation() throws IOException {
        assertThatThrownBy(
                        () ->
                                RuStateDumaProvider.parse(
                                        MAPPER.readTree("{\"last_convocation\":9,\"persons\":[]}")))
                .isInstanceOf(ListIngestionException.class);
        assertThatThrownBy(() -> RuStateDumaProvider.parse(MAPPER.readTree("{\"persons\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
