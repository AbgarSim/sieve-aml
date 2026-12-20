package dev.sieve.ingest.bsmou;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.PscDetentions.Detention;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BlackSeaMouDetentionProviderTest {

    // The detention pages for December 2026 (2 of 5 rows) and October 2026 (2 of 15 rows), read in
    // the browser on 2026-12-19 and kept byte for byte. The twelve months to December 2026 held
    // 210 detentions of 184 ships.
    private static final URI FORM =
            URI.create("http://localhost/public_det/?action=getinspections");
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byImo;

    @BeforeAll
    static void fetchSample() throws Exception {
        entities = fetch(mockClient(null));
        byImo =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.identifiers().get(0).value(), Function.identity()));
    }

    private static List<SanctionedEntity> fetch(HttpClient client) throws Exception {
        return new BlackSeaMouDetentionProvider(
                        FORM,
                        client,
                        Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC))
                .fetch();
    }

    /** November back to January first (October is the second), then December as the download. */
    @SuppressWarnings("unchecked")
    private static HttpClient mockClient(ArgumentCaptor<HttpRequest> requests) throws Exception {
        String december = resource("/black_sea_mou_detention_sample.html");
        String empty =
                december.substring(0, december.indexOf("<tr class=\"even\""))
                        + "</table></form></div>";
        List<HttpResponse<byte[]>> pages = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            pages.add(
                    response(
                            i == 1
                                    ? resource("/black_sea_mou_detention_sample_october.html")
                                    : empty));
        }
        pages.add(response(december));
        HttpClient client = mock(HttpClient.class);
        when(client.send(
                        requests == null ? any(HttpRequest.class) : requests.capture(),
                        any(HttpResponse.BodyHandler.class)))
                .thenReturn(
                        pages.get(0), pages.subList(1, pages.size()).toArray(HttpResponse[]::new));
        return client;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(String body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static String resource(String name) throws Exception {
        try (InputStream in = BlackSeaMouDetentionProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldPostTheDetentionFormForTwelveMonths() throws Exception {
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        fetch(mockClient(requests));
        assertThat(requests.getAllValues()).hasSize(12);
        assertThat(requests.getAllValues())
                .allSatisfy(
                        r -> {
                            assertThat(r.method()).isEqualTo("POST");
                            assertThat(r.uri()).isEqualTo(FORM);
                        });
        assertThat(BlackSeaMouDetentionProvider.form(YearMonth.of(2026, 10)))
                .isEqualTo("year=2026&month=10&authority=0&held=0");
    }

    @Test
    void shouldReadOneVesselPerImoNumberNewestDetentionFirst() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("SEREEN AMWAJ", "SHELEKHOV", "PACIFIC M");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.VESSEL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.BLACK_SEA_MOU_DETENTION);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.id())
                                    .isEqualTo("black-sea-mou-" + e.identifiers().get(0).value());
                        });
    }

    @Test
    void shouldReadTheShipParticularsAndDetention() {
        SanctionedEntity ship = byImo.get("9414759");
        assertThat(ship.identifiers())
                .containsExactly(new Identifier(IdentifierType.IMO_NUMBER, "9414759", null, null));
        assertThat(ship.vessel().flag()).isEqualTo("MH");
        assertThat(ship.vessel().type()).isEqualTo("Bulk carrier");
        assertThat(ship.vessel().tonnage()).isEqualTo(20809);
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Detained at Constanta (Romania) on 2026-12-10, released 2026-12-14 (4"
                                + " deficiencies listed)");
        assertThat(ship.remarks())
                .isEqualTo(
                        "Built: 2009-07-30\nClassification society: KOREAN REGISTER\n"
                                + "Company: Helios Ship Management GmbH And Co KG");
    }

    @Test
    void shouldReadAnEmptyReleaseCellAsStillDetainedAndMergeMonths() {
        SanctionedEntity ship = byImo.get("8721519");
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Detained at Novorossiisk (Russian Federation) on 2026-12-03, not released"
                                + " when listed (2 deficiencies listed)",
                        "Detained at Trabzon (Türkiye) on 2026-10-21, released 2026-10-30 (4"
                                + " deficiencies listed)");
        assertThat(ship.listedDate()).isEqualTo(Instant.parse("2026-10-21T00:00:00Z"));
        assertThat(byImo.get("7041053").listingReasons().get(0))
                .startsWith("Detained at Midia (Romania) on 2026-10-31, not released");
    }

    @Test
    void shouldFailWhenThePageHasNoDetentionTable() {
        assertThatThrownBy(
                        () ->
                                BlackSeaMouDetentionProvider.detentions(
                                        "<div><table><tr><td>Year</td></tr></table></div>"))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no detention table");
    }

    @Test
    void shouldReadTheRowsOfOneMonth() throws Exception {
        List<Detention> rows =
                BlackSeaMouDetentionProvider.detentions(
                        resource("/black_sea_mou_detention_sample_october.html"));
        assertThat(rows).extracting(Detention::imo).containsExactly("7041053", "8721519");
        assertThat(rows.get(0).released()).isNull();
    }
}
