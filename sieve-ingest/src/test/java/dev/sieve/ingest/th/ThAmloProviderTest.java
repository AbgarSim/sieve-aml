package dev.sieve.ingest.th;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ThAmloProviderTest {

    private static final ThAmloProvider PROVIDER =
            new ThAmloProvider(URI.create("http://localhost/dplth/"), HttpClient.newHttpClient());

    // Seven rows of the real page (read 2026-12-17), one of them blanked out by the office.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ThAmloProviderTest.class.getResourceAsStream("/th/amlo_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldSkipBlankedRows() throws Exception {
        assertThat(sample())
                .hasSize(6)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "th-amlo-17178",
                        "th-amlo-17181",
                        "th-amlo-17183",
                        "th-amlo-17195",
                        "th-amlo-17196",
                        "th-amlo-70835");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.TH_AMLO);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("AMRAN MING");
        assertThat(e.primaryName().script()).isEqualTo(ScriptType.LATIN);
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("อำรัน มิง");
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.identifiers()).isEmpty();
        assertThat(e.remarks()).contains("Status: บุคคลที่ถูกกำหนด");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldReadPassports() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(3).identifiers())
                .extracting(i -> i.value())
                .containsExactly("ON0110517", "OJ0308545", "OT0425800", "OC0819857");
        assertThat(all.get(5).identifiers()).hasSize(1);
        assertThat(all.get(5).identifiers().get(0).value()).isEqualTo("AA6245943");
        assertThat(all.get(5).identifiers().get(0).remarks()).isEqualTo("Expires 14/07/2021");
    }

    @Test
    void shouldAddDetailPage() throws Exception {
        String list, detail;
        try (InputStream in = ThAmloProviderTest.class.getResourceAsStream("/th/amlo_sample.html");
                InputStream d =
                        ThAmloProviderTest.class.getResourceAsStream(
                                "/th/amlo_detail_17195.html")) {
            list = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            detail = new String(d.readAllBytes(), StandardCharsets.UTF_8);
        }
        SanctionedEntity e = ThAmloProvider.parse(list, Map.of("17195", detail)).get(3);
        assertThat(e.primaryName().fullName()).isEqualTo("LUKMAN PAENAEH");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1970, 7, 30));
        assertThat(e.identifiers())
                .extracting(i -> i.type())
                .contains(IdentifierType.NATIONAL_ID, IdentifierType.PASSPORT);
        assertThat(e.addresses()).isEmpty();
        assertThat(e.remarks()).contains("Designation order: 020/2556");
    }

    @Test
    void shouldConvertBuddhistEraDates() {
        assertThat(ThAmloProvider.buddhistDate("01-01-2513")).isEqualTo(LocalDate.of(1970, 1, 1));
        assertThat(ThAmloProvider.buddhistDate("")).isNull();
    }

    @Test
    void shouldFailOnChangedLayout() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><table><tr><td>x</td></tr></table></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
