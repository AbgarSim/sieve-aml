package dev.sieve.ingest.tokyomou;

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
import dev.sieve.core.model.NameInfo;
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
import java.time.LocalDate;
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

class TokyoMouDetentionProviderTest {

    // Rows of the APCIS "Save excel" answers for December 2026 (3 of 80 rows) and February 2026 (2
    // of 111 rows), read in the browser on 2026-12-19 and kept byte for byte. The twelve months
    // to December 2026 held 1,706 detentions of 1,532 ships.
    private static final URI FORM =
            URI.create("http://localhost/isss/public_apcis.php?Mode=DetList");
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
        return new TokyoMouDetentionProvider(
                        FORM,
                        client,
                        Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC))
                .fetch();
    }

    /** November back to January first (February is the tenth), then December as the download. */
    @SuppressWarnings("unchecked")
    private static HttpClient mockClient(ArgumentCaptor<HttpRequest> requests) throws Exception {
        String december = resource("/tokyo_mou_detention_sample.html");
        String headerOnly = december.substring(0, december.indexOf("<tr class="));
        List<HttpResponse<byte[]>> later = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            later.add(
                    response(
                            i == 9
                                    ? resource("/tokyo_mou_detention_sample_february.html")
                                    : headerOnly));
        }
        later.add(response(december));
        HttpClient client = mock(HttpClient.class);
        when(client.send(
                        requests == null ? any(HttpRequest.class) : requests.capture(),
                        any(HttpResponse.BodyHandler.class)))
                .thenReturn(
                        later.get(0), later.subList(1, later.size()).toArray(HttpResponse[]::new));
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
        try (InputStream in = TokyoMouDetentionProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldPostTheSaveExcelFormForTwelveMonths() throws Exception {
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        fetch(mockClient(requests));
        assertThat(requests.getAllValues()).hasSize(12);
        assertThat(requests.getAllValues())
                .allSatisfy(
                        r -> {
                            assertThat(r.method()).isEqualTo("POST");
                            assertThat(r.uri()).isEqualTo(FORM);
                        });
        assertThat(TokyoMouDetentionProvider.form(YearMonth.of(2026, 2)))
                .isEqualTo(
                        "Mode=SaveDetList&MOU=TMOU&Auth=&Src=online&Type=Auth&Month=02&Year=2026"
                                + "&SaveFile=1");
    }

    @Test
    void shouldReadOneVesselPerImoNumberNewestDetentionFirst() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("HANTONG LUCKY", "SETTEBELLO", "YASA VENUS", "TONG DA 1");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.VESSEL);
                            assertThat(e.listSource()).isEqualTo(ListSource.TOKYO_MOU_DETENTION);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.id())
                                    .isEqualTo("tokyo-mou-" + e.identifiers().get(0).value());
                        });
    }

    @Test
    void shouldReadTheShipParticularsAndDetention() {
        SanctionedEntity ship = byImo.get("9848118");
        assertThat(ship.identifiers())
                .containsExactly(new Identifier(IdentifierType.IMO_NUMBER, "9848118", null, null));
        assertThat(ship.vessel().flag()).isEqualTo("Marshall Islands");
        assertThat(ship.vessel().type()).isEqualTo("Bulk carrier");
        assertThat(ship.vessel().tonnage()).isEqualTo(34508);
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Detained at Port Kembla, NSW, Australia on 2026-12-01, released"
                                + " 2026-12-03 (1 deficiency listed)");
        assertThat(ship.remarks())
                .isEqualTo(
                        "Built: 2015-12-15\nClassification society: Bureau Veritas (BV)\n"
                                + "Company: YA-SA SHIPMANAGEMENT & TRADING SA (YA-SA GEMI"
                                + " ISLETMECILIGI VE TICARET AS)");
        assertThat(ship.listedDate()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void shouldSayWhenAShipIsStillDetained() {
        assertThat(byImo.get("9162916").listingReasons())
                .containsExactly(
                        "Detained at Yangpu Pt, China on 2026-12-04, not released when listed"
                                + " (4 deficiencies listed)");
    }

    @Test
    void shouldMergeDetentionsOfTheSameShipInDifferentMonths() {
        SanctionedEntity ship = byImo.get("1062689");
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Detained at Taizhou, Jiangsu, China on 2026-12-08, released 2026-12-14 (5"
                                + " deficiencies listed)",
                        "Detained at Zhangjiagang, China on 2026-02-07, released 2026-02-24 (3"
                                + " deficiencies listed)");
        assertThat(ship.listedDate()).isEqualTo(Instant.parse("2026-02-07T00:00:00Z"));
        assertThat(ship.aliases()).extracting(NameInfo::fullName).isEmpty();
    }

    @Test
    void shouldLeaveOutAnUnknownCompany() {
        assertThat(byImo.get("1161045").remarks()).doesNotContain("Company");
    }

    @Test
    void shouldFailWhenTheColumnsChange() {
        assertThatThrownBy(
                        () ->
                                TokyoMouDetentionProvider.detentions(
                                        "<table><tr><td>Name</td><td>Flag</td></tr>"))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("columns changed");
    }

    @Test
    void shouldReadTheRowsOfAMonthWithoutAClosingTableTag() throws Exception {
        List<Detention> rows =
                TokyoMouDetentionProvider.detentions(
                        resource("/tokyo_mou_detention_sample_february.html"));
        assertThat(rows).extracting(Detention::imo).containsExactly("1161045", "1062689");
        assertThat(rows.get(0).detained()).isEqualTo(LocalDate.of(2026, 2, 2));
    }
}
