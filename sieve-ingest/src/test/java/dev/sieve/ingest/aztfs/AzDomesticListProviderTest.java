package dev.sieve.ingest.aztfs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AzDomesticListProviderTest {

    private static final AzDomesticListProvider PROVIDER =
            new AzDomesticListProvider(
                    URI.create("http://localhost/en/olkedaxili-siyahi"),
                    HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = AzDomesticListProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    // The first six of 36 people in the real XML file linked from hms.gov.az, fetched 2026-12-20.
    private static List<SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("az_fiu_sanctions_sample.xml"));
    }

    @Test
    void shouldFindXmlLinkOnPage() throws Exception {
        String page = new String(resource("az_fiu_sanctions_page.html"), StandardCharsets.UTF_8);
        assertThat(AzDomesticListProvider.xmlLink(page))
                .isEqualTo(
                        "https://hms.gov.az/uploads/list/1/76f9249ad1975c2308115fa9954d3e94.xml?v=1755866308");
    }

    @Test
    void shouldReadEveryPersonWhenFileIsParsed() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "az-tfs-001",
                        "az-tfs-002",
                        "az-tfs-003",
                        "az-tfs-004",
                        "az-tfs-005",
                        "az-tfs-006");
    }

    @Test
    void shouldReadNamesAndBirthDateWhenPersonIsListed() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.AZ_DOMESTIC_SANCTIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("NAMIG AGHALAROV RASHID");
        assertThat(e.primaryName().givenName()).isEqualTo("NAMIG");
        assertThat(e.primaryName().familyName()).isEqualTo("AGHALAROV");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Ağalarov Namiq Rəşid oğlu");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1978, 10, 15));
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("AZ-DOMESTIC");
    }

    @Test
    void shouldFailWhenBodyIsNotXml() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html>gone</html".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenRootIsNotTheConsolidatedList() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><body/></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
