package dev.sieve.ingest.cocamara;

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

class CoCamaraProviderTest {

    // The departamentosInfo script of the representatives page read on 2026-12-19, trimmed to 7 of
    // its 38 constituencies and 9 of its 182 representatives; telephone numbers and e-mail
    // addresses blanked.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] html;
        try (InputStream in =
                CoCamaraProviderTest.class.getResourceAsStream("/co_camara_sample.html")) {
            html = in.readAllBytes();
        }
        entities = provider().parseResponse(html);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static CoCamaraProvider provider() {
        return new CoCamaraProvider(
                URI.create("http://localhost/representantes/"), HttpClient.newHttpClient());
    }

    @Test
    void shouldReadEveryRepresentativeOfEveryConstituency() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Mónica Karina Bocanegra Pantoja",
                        "Orlando Rayo Acosta",
                        "Bleidy del Carmen Pérez Ballestas",
                        "Carol Stefanny Borda Acevedo",
                        "Alejandro Castillo Gaitán",
                        "Pedro Alejandro Murcia Lamprea",
                        "Carlos Mario Calvo Largo",
                        "Anyela Viviana Guanga Marquínez",
                        "Aída Marina Quilcué Vivas");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("CO");
                        });
    }

    @Test
    void shouldUseTheProfileSlugForIdAndLink() {
        SanctionedEntity member = byName.get("Orlando Rayo Acosta");
        assertThat(member.id()).isEqualTo("co-rep-orlando-rayo-acosta");
        assertThat(member.links().get(0).url())
                .isEqualTo("https://www.camara.gov.co/representantes/orlando-rayo-acosta");
    }

    @Test
    void shouldDescribePartyConstituencyAndCommittees() {
        assertThat(byName.get("Mónica Karina Bocanegra Pantoja").remarks())
                .isEqualTo(
                        "Member of the Chamber of Representatives (Colombia); party: Partido"
                                + " Liberal Colombiano; constituency: AMAZONAS; committees: Comisión"
                                + " Primera Constitucional Permanente (Constitucional), Comisión Legal"
                                + " de Cuentas (Legal)");
        assertThat(byName.get("Anyela Viviana Guanga Marquínez").remarks())
                .isEqualTo(
                        "Member of the Chamber of Representatives (Colombia); party: Consejo"
                                + " Comunitario El Naranjo; constituency: NEGRITUDES");
    }

    @Test
    void shouldNotKeepContactDetails() {
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.remarks()).doesNotContain("@").doesNotContain("Ext"));
    }

    @Test
    void shouldFailWhenThePageHasNoRepresentatives() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "<html>nothing</html>"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no departamentosInfo");
    }
}
