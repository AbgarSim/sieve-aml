package dev.sieve.ingest.mhnitijela;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MhNitijelaProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MhNitijelaProviderTest.class.getResourceAsStream("/mh_nitijela_sample.html")) {
            return MhNitijelaProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenThePageIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "mh-nitijela-hilda-c-heine",
                        "mh-nitijela-brenson-s-wase",
                        "mh-nitijela-isaac-zachras",
                        "mh-nitijela-hilton-t-kendall",
                        "mh-nitijela-jess-gasper-jr",
                        "mh-nitijela-hiroshi-v-yamamura",
                        "mh-nitijela-jack-j-ading",
                        "mh-nitijela-kessai-h-note");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("MH");
                        });
    }

    @Test
    void shouldSplitOffTheStyleAndNameTheOfficeWhenTheMemberIsPresident() throws Exception {
        SanctionedEntity president = sample().get(0);

        assertThat(president.primaryName().fullName()).isEqualTo("Hilda C. Heine");
        assertThat(president.primaryName().title()).isEqualTo("Her Excellency Dr.");
        assertThat(president.remarks())
                .isEqualTo(
                        "President of the Republic of the Marshall Islands, member of the"
                                + " Nitijela of the Marshall Islands for Aur Atoll");
    }

    @Test
    void shouldReadTheDateOfBirthWhenThePanelGivesOne() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).datesOfBirth()).containsExactly(LocalDate.of(1952, 5, 28));
        assertThat(entities.get(6).datesOfBirth()).containsExactly(LocalDate.of(1960, 9, 1));
        assertThat(entities.get(6).remarks())
                .isEqualTo(
                        "Senator in the Nitijela of the Marshall Islands for Enewetak and Ujelang"
                                + " Atoll");
    }

    @Test
    void shouldDropTheIconMarkerWhenTheHeadingCarriesOne() throws Exception {
        SanctionedEntity minister = sample().get(4);

        assertThat(minister.primaryName().fullName()).isEqualTo("Jess Gasper Jr.");
        assertThat(minister.primaryName().title()).isEqualTo("Honorable");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> MhNitijelaProvider.parse("<div></div>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
