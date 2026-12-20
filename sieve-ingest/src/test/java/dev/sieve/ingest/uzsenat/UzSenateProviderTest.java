package dev.sieve.ingest.uzsenat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class UzSenateProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UzSenateProviderTest.class.getResourceAsStream("/uz_senate_sample.json")) {
            return UzSenateProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEverySenatorWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "uz-sen-39",
                        "uz-sen-31",
                        "uz-sen-35",
                        "uz-sen-15",
                        "uz-sen-260",
                        "uz-sen-108");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("UZ");
                        });
    }

    @Test
    void shouldMapTheChairWhenTheSenatorHasNoCommittee() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Narbayeva Tanzila Kamalovna");
        assertThat(s.remarks())
                .isEqualTo(
                        "Senator, Senate of the Oliy Majlis of Uzbekistan;"
                                + " post: O‘zbekiston Respublikasi Oliy Majlisi Senati Raisi");
        assertThat(s.images())
                .extracting(EntityImage::url)
                .containsExactly(
                        "https://senat.uz/media/person/avatar/32Gts1downBa0R270Q4ReivDnDBHIq.jpg");
    }

    @Test
    void shouldKeepThePostAndCommitteeWhenTheSenatorHoldsAnOutsidePost() throws Exception {
        assertThat(sample().get(3).remarks())
                .isEqualTo(
                        "Senator, Senate of the Oliy Majlis of Uzbekistan;"
                                + " post: Buxoro viloyati hokimi; committee: Xalqaro"
                                + " munosabatlar, tashqi iqtisodiy aloqalar, xorijiy"
                                + " investitsiyalar va turizm masalalari qo‘mitasi");
    }

    @Test
    void shouldTrimTrailingSpacesWhenTheNameHasThem() throws Exception {
        assertThat(sample().get(5).primaryName().fullName()).isEqualTo("Pardayev Nusuratulla");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoSenators() {
        assertThatThrownBy(
                        () ->
                                UzSenateProvider.parse(
                                        new ObjectMapper()
                                                .readTree(
                                                        "{\"data\":{\"count\":0,\"results\":[]}}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
