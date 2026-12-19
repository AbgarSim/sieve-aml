package dev.sieve.ingest.hkicac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class HkIcacWantedProviderTest {

    private static final String BASE = "https://www.icac.org.hk";

    @Test
    void shouldReadEachMainListCardOnceAsWantedIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "hk-icac-86",
                        "hk-icac-82",
                        "hk-icac-81",
                        "hk-icac-74",
                        "hk-icac-61",
                        "hk-icac-16",
                        "hk-icac-34",
                        "hk-icac-30",
                        "hk-icac-28",
                        "hk-icac-5");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.HK_ICAC_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                        });
    }

    @Test
    void shouldSplitFamilyNameAndKeepEnglishNameAsAlias() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity lee = entities.get(3);
        SanctionedEntity auYeung = entities.get(7);

        assertThat(lee.primaryName().fullName()).isEqualTo("LEE Man-ho");
        assertThat(lee.primaryName().familyName()).isEqualTo("LEE");
        assertThat(lee.primaryName().givenName()).isEqualTo("Man-ho");
        assertThat(lee.aliases()).extracting(NameInfo::fullName).containsExactly("Leos LEE");
        assertThat(auYeung.primaryName().familyName()).isEqualTo("AU YEUNG");
        assertThat(auYeung.primaryName().givenName()).isEqualTo("Wai-keung");
        assertThat(auYeung.aliases()).isEmpty();
    }

    @Test
    void shouldKeepPhotoAndCasePageButSkipPlaceholderPhoto() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity wong = entities.get(1);

        assertThat(wong.images())
                .containsExactly(
                        new EntityImage(
                                BASE
                                        + "/thumbnail300By390.ashx?src=/filemanager/WantedPerson/en/upload/82/WONG%20Ho-tin.jpg",
                                null,
                                BASE + "/en/rc/wanted/index_id_82.html",
                                "ICAC",
                                null));
        assertThat(wong.links())
                .containsExactly(
                        new EntityLink(
                                BASE + "/en/rc/wanted/index_id_82.html",
                                "ICAC wanted person page",
                                LinkKind.SOURCE_PAGE,
                                null));
        assertThat(entities.get(0).images()).isEmpty();
    }

    @Test
    void shouldFailWhenPageHasNoCards() {
        byte[] html =
                "<html><body><p>Maintenance</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new HkIcacWantedProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                HkIcacWantedProviderTest.class.getResourceAsStream("/hk_icac_wanted_sample.html")) {
            return new HkIcacWantedProvider().parseResponse(in.readAllBytes());
        }
    }
}
