package dev.sieve.ingest.usss;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsSecretServiceWantedProviderTest {

    private static final String BASE = "https://www.secretservice.gov";

    @Test
    void shouldReadEveryCardAsWantedIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Sergey Sergeevich IVANOV",
                        "Timur Kamilevich SHAKHMAMETOV",
                        "Denis Gennadievich KULKOV",
                        "Aleksandr MIRA SERDA",
                        "Daren LI",
                        "Volodymyr Iuriyovych KADARIYA",
                        "Oleksandr Vitalyevich IEREMENKO",
                        "Artem Viacheslavovich RADCHENKO",
                        "Tim Vakhaevich STIGAL",
                        "Vitaly Nikolayevich KOVALEV",
                        "Oleksandr TSERKOVNYI");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_SECRET_SERVICE_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                            assertThat(e.images()).hasSize(1);
                        });
        assertThat(entities.get(3).id()).isEqualTo("us-usss-miraserda");
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldSplitCapitalisedFamilyName() throws Exception {
        SanctionedEntity miraSerda = parseSample().get(3);

        assertThat(miraSerda.primaryName().givenName()).isEqualTo("Aleksandr");
        assertThat(miraSerda.primaryName().familyName()).isEqualTo("MIRA SERDA");
    }

    @Test
    void shouldKeepRewardPhotoAndFugitivePage() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity li = entities.get(4);

        assertThat(li.remarks()).isEqualTo("Reward offered: $4M");
        assertThat(entities.get(9).remarks()).isNull();
        assertThat(li.links())
                .containsExactly(
                        new EntityLink(
                                BASE + "/investigations/mostwanted/li",
                                "Secret Service most wanted page",
                                LinkKind.SOURCE_PAGE,
                                null));
        assertThat(li.images())
                .containsExactly(
                        new EntityImage(
                                BASE
                                        + "/sites/default/files/styles/webp_original_size/public/2026-04/LI-Daren-Photo3.png.webp?itok=mM1QDLZ-",
                                null,
                                BASE + "/investigations/mostwanted/li",
                                "U.S. Secret Service",
                                null));
    }

    @Test
    void shouldFailWhenPageHasNoCards() {
        byte[] html =
                "<html><body><p>Maintenance</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new UsSecretServiceWantedProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                UsSecretServiceWantedProviderTest.class.getResourceAsStream(
                        "/us_ss_wanted_sample.html")) {
            return new UsSecretServiceWantedProvider().parseResponse(in.readAllBytes());
        }
    }
}
