package dev.sieve.ingest.kimaneaba;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KiManeabaProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                KiManeabaProviderTest.class.getResourceAsStream("/ki_maneaba_sample.html")) {
            return KiManeabaProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Alexander Teabo",
                        "Auria Kitina",
                        "Banuera Berina",
                        "Teuea Toatu",
                        "Taneti Maamau",
                        "Tibanga Taratai");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("KI");
                        });
        assertThat(entities.get(0).id()).isEqualTo("ki-mp-5cd112c36aa6");
        assertThat(entities.get(4).id()).isEqualTo("ki-mp-6586a698fe09");
    }

    @Test
    void shouldMoveTheHonorificToTheTitleWhenTheNameStartsWithOne() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().title()).isEqualTo("Hon.");
        assertThat(entities.get(3).primaryName().title()).isEqualTo("Hon. Dr");
        assertThat(entities.get(4).primaryName().title()).isEqualTo("H.E");
        assertThat(entities.get(5).primaryName().title()).isEqualTo("Hon.");
    }

    @Test
    void shouldReadConstituencyPartyAndPhotoWhenRowHasThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the Maneaba ni Maungatabu for Butaritari (Kiribati);"
                                + " party: Tobwaan Kiribati Party");
        assertThat(entities.get(2).remarks())
                .isEqualTo("Member of the Maneaba ni Maungatabu for Kuria (Kiribati)");
        assertThat(entities.get(0).images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://www.parliament.gov.ki/images/MPs-photos/Hon%20Minister%20Alexander%20Teabo.png"));
    }

    @Test
    void shouldFailWhenPageHasNoMembersTable() {
        assertThatThrownBy(() -> KiManeabaProvider.parse("<html><body></body></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
