package dev.sieve.ingest.trtbmm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TrTbmmProviderTest {

    // Three of the 81 electoral districts of the list read on 2026-12-19 (Adana, Adıyaman and
    // İstanbul), trimmed to a few deputies each. The live list held 591 deputies.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] html;
        try (InputStream in =
                TrTbmmProviderTest.class.getResourceAsStream("/tr_tbmm_sample.html")) {
            html = in.readAllBytes();
        }
        entities = provider().parseResponse(html);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static TrTbmmProvider provider() {
        return new TrTbmmProvider(
                URI.create("http://localhost/milletvekili/AllList"), HttpClient.newHttpClient());
    }

    @Test
    void shouldReadEveryDeputyOfEveryDistrict() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Abdullah DOĞRU",
                        "Ahmet ZENBİLCİ",
                        "Ayhan BARUT",
                        "Ayşe Sibel ERSOY",
                        "Hüseyin ÖZHAN",
                        "İshak ŞAN",
                        "Mustafa ALKAYIŞ",
                        "Resul KURT",
                        "Adem YILDIRIM",
                        "Ahmet ŞIK",
                        "Ahmet Ersagun YÜCEL");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("TR");
                        });
    }

    @Test
    void shouldUseTheDeputyIdForIdAndLink() {
        SanctionedEntity deputy = byName.get("Abdullah DOĞRU");
        assertThat(deputy.id()).isEqualTo("tr-mp-f72877c2-dbf7-037b-e050-007f01005610");
        assertThat(deputy.links().get(0).url())
                .isEqualTo(
                        "https://www.tbmm.gov.tr/milletvekili/milletvekilidetay?DonemId="
                                + "134155f0-c3d6-4d24-893b-f3a2ef695ae7&Id="
                                + "f72877c2-dbf7-037b-e050-007f01005610");
    }

    @Test
    void shouldSplitGivenNameAndSurnameInCapitals() {
        SanctionedEntity deputy = byName.get("Ayşe Sibel ERSOY");
        assertThat(deputy.primaryName().givenName()).isEqualTo("Ayşe Sibel");
        assertThat(deputy.primaryName().familyName()).isEqualTo("ERSOY");
        assertThat(byName.get("İshak ŞAN").primaryName().givenName()).isEqualTo("İshak");
        assertThat(TrTbmmProvider.split("Tulay HATIMOĞULLARI ORUÇ"))
                .containsExactly("Tulay", "HATIMOĞULLARI ORUÇ");
    }

    @Test
    void shouldDescribePartyAndDistrictAndDecodeEntities() {
        assertThat(byName.get("Abdullah DOĞRU").remarks())
                .isEqualTo(
                        "Member of the Grand National Assembly (Türkiye); party: AK Parti;"
                                + " electoral district: ADANA");
        assertThat(byName.get("Ahmet ZENBİLCİ").remarks())
                .contains("party: BAĞIMSIZ (independent)");
        assertThat(byName.get("Ahmet ŞIK").remarks())
                .isEqualTo(
                        "Member of the Grand National Assembly (Türkiye); party: TİP;"
                                + " electoral district: İSTANBUL");
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "<div>nothing</div>"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no deputies");
    }
}
