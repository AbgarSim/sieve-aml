package dev.sieve.ingest.usice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class UsIceMostWantedProviderTest {

    private static final String BASE = "https://www.ice.gov";

    @Test
    void shouldReadEveryCardAsWantedIndividualWithFullName() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Yulan Andony Archaga Carías",
                        "Julian Bocanegra-Lupian",
                        "Jose Calix-Lopez",
                        "Omar Guillermo Cuen-Lugo",
                        "Fredy Gonzales-Gamboa",
                        "JOSE ORLANDO GONZALEZ MEDINA",
                        "Jose Martin Gonzalez-Lopez",
                        "Raul Antonio De La Santisima T Gorrin Belisario",
                        "Antonio Feliciano Guaman-Paredes",
                        "Jose Isidro Gutierrez-Marez",
                        "Ivan Archivaldo Guzmán Salazar",
                        "Jesus Alfredo Guzmán Salazar");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.US_ICE_MOST_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                            assertThat(e.id()).startsWith("us-ice-");
                        });
        assertThat(entities.get(3).id()).isEqualTo("us-ice-cuen-lugo");
        assertThat(entities.get(1).primaryName().familyName()).isEqualTo("Bocanegra-Lupian");
        assertThat(entities.get(1).primaryName().givenName()).isEqualTo("Julian");
    }

    @Test
    void shouldKeepChargesRewardPhotoAndFugitivePage() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity archaga = entities.get(0);

        assertThat(archaga.remarks())
                .isEqualTo(
                        "Wanted for: Firearm Possession; Gang Membership; Narcotics; Reward offered");
        assertThat(entities.get(1).remarks()).isEqualTo("Wanted for: Immigration Violations");
        assertThat(archaga.images())
                .containsExactly(
                        new EntityImage(
                                BASE
                                        + "/sites/default/files/images/most_wanted/YulanAndonyArchagaCarias.jpg",
                                null,
                                BASE + "/most-wanted/archaga-carias",
                                "U.S. Immigration and Customs Enforcement",
                                null));
        assertThat(archaga.links())
                .containsExactly(
                        new EntityLink(
                                BASE + "/most-wanted/archaga-carias",
                                "ICE most wanted page",
                                LinkKind.SOURCE_PAGE,
                                null));
    }

    @Test
    void shouldReadLastPageNumberFromPager() throws Exception {
        assertThat(UsIceMostWantedProvider.lastPage(new String(sample(), StandardCharsets.UTF_8)))
                .isEqualTo(2);
        assertThat(UsIceMostWantedProvider.lastPage("<html></html>")).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRequestEveryPageAndDropRepeatedCards() throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> page = mock(HttpResponse.class);
        when(page.statusCode()).thenReturn(200);
        when(page.body()).thenReturn(sample());
        when(page.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        when(client.send(requests.capture(), any(HttpResponse.BodyHandler.class))).thenReturn(page);

        List<SanctionedEntity> result =
                new UsIceMostWantedProvider(URI.create(BASE + "/most-wanted"), client).fetch();

        assertThat(requests.getAllValues())
                .extracting(r -> r.uri().toString())
                .containsExactly(
                        BASE + "/most-wanted?page=0",
                        BASE + "/most-wanted?page=1",
                        BASE + "/most-wanted?page=2",
                        BASE + "/most-wanted?page=0");
        assertThat(result).hasSize(12);
    }

    @Test
    void shouldFailWhenPageHasNoCards() {
        byte[] html =
                "<html><body><p>Maintenance</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new UsIceMostWantedProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        return new UsIceMostWantedProvider().parseResponse(sample());
    }

    private static byte[] sample() throws Exception {
        try (InputStream in =
                UsIceMostWantedProviderTest.class.getResourceAsStream(
                        "/us_ice_wanted_sample.html")) {
            return in.readAllBytes();
        }
    }
}
