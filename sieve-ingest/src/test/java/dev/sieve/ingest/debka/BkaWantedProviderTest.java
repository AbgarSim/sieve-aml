package dev.sieve.ingest.debka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BkaWantedProviderTest {

    private static final String BASE =
            "https://www.bka.de/DE/IhreSicherheit/Fahndungen/Personen/BekanntePersonen/";
    private static final String LIST =
            "https://www.bka.de/SiteGlobals/Forms/Suche/Fahndungsliste_Personenfahndung_Formular.html"
                    + "?nn=231778&cl2Categories_Art=bekannte_person&facetted=true";

    @Test
    void shouldReadEveryNamedRowAsWantedIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Hans-Ullrich FISCHER",
                        "Dijvar GÜNDÜZ",
                        "Daniil Maksimovich SHCHUKIN",
                        "Andrey MURAVYOV",
                        "Norman Volker FRANZ",
                        "Ernst-Volker Wilhelm STAUB",
                        "Jan MARSALEK",
                        "David MARTIROSIAN",
                        "Khadzhimurat CHICHAEV");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.DE_BKA_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                            assertThat(e.id()).matches("de-bka-[0-9a-f]{12}");
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldSplitFamilyAndGivenNameAndDropAcademicTitle() throws Exception {
        SanctionedEntity fischer = parseSample().get(0);

        assertThat(fischer.primaryName().givenName()).isEqualTo("Hans-Ullrich");
        assertThat(fischer.primaryName().familyName()).isEqualTo("FISCHER");
    }

    @Test
    void shouldKeepOffenceAsProgramAndSceneAndTimeInRemarks() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity fischer = entities.get(0);
        SanctionedEntity gunduz = entities.get(1);
        SanctionedEntity staub = entities.get(5);

        assertThat(fischer.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("Brandstiftung"));
        assertThat(fischer.remarks())
                .isEqualTo("Crime scene: Weimar, Thüringen\nTime of offence: 13.09.2026");
        assertThat(fischer.links())
                .containsExactly(
                        new EntityLink(
                                BASE + "Schwere_Brandstiftung_Jena/Sachverhalt.html",
                                "BKA wanted notice",
                                LinkKind.SOURCE_PAGE,
                                null));
        assertThat(gunduz.programs()).isEmpty();
        assertThat(staub.remarks()).isNull();
    }

    @Test
    void shouldUseListTeaserAsPhotoWhenCasePageIsNotRead() throws Exception {
        SanctionedEntity marsalek = parseSample().get(6);

        assertThat(marsalek.images())
                .containsExactly(
                        new EntityImage(
                                BASE
                                        + "Jan_Marsalek_wirecard/Bild_Marsalek_2019.jpg?__blob=wide&v=19",
                                null,
                                BASE + "Jan_Marsalek_wirecard/Sachverhalt.html",
                                "Bundeskriminalamt",
                                null));
    }

    @Test
    void shouldReadPersonalDetailsFromCasePage() throws Exception {
        BkaWantedProvider.Details details = details("dms");

        assertThat(details.datesOfBirth()).containsExactly(LocalDate.of(1994, 10, 5));
        assertThat(details.placesOfBirth()).containsExactly("Krasnodarskiy (Russland)");
        assertThat(details.nationalities()).containsExactly("russisch");
        assertThat(details.gender()).isEqualTo(Gender.MALE);
        assertThat(details.whereabouts()).isEqualTo("mutmaßlich Russland");
        assertThat(details.updated()).isEqualTo(Instant.parse("2026-03-30T00:00:00Z"));
        assertThat(details.aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(
                        tuple("Oneiilk2", NameStrength.WEAK),
                        tuple("Oneillk2", NameStrength.WEAK),
                        tuple("Oneillk22", NameStrength.WEAK),
                        tuple("UNKN", NameStrength.WEAK),
                        tuple("GandCrab", NameStrength.WEAK));
        assertThat(details.portrait().url())
                .isEqualTo(BASE + "CC_BW/DMS/Teaser.png?__blob=thumbnail&v=1");
        assertThat(details.portrait().credit()).isEqualTo("Bundeskriminalamt");
    }

    @Test
    void shouldPairFamilyAndGivenNamesWhenAliasCarriesBirthDate() throws Exception {
        assertThat(details("nvf").aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(
                        tuple("Michael Stuever", NameStrength.STRONG),
                        tuple("Carsten Müller", NameStrength.STRONG));
    }

    @Test
    void shouldReadEveryNationalityWhenListedInSeparateValues() throws Exception {
        assertThat(details("dm").nationalities()).containsExactly("armenisch", "georgisch");
    }

    @Test
    void shouldKeepPartialBirthDateOutOfDatesAndUnknownPlaceOut() throws Exception {
        BkaWantedProvider.Details details = details("ma");

        assertThat(details.datesOfBirth()).isEmpty();
        assertThat(details.unparsedBirthDate()).isEqualTo("15.05. / Geburtsjahr unbekannt");
        assertThat(details.placesOfBirth()).isEmpty();
        assertThat(details.whereabouts()).isNull();
    }

    @Test
    void shouldReadPhotoCreditWhenCasePageNamesOne() {
        String html =
                "<p class=\"picture links\"><span class=\"wrapper\"><img src=\"https://www.bka.de/a.jpg\""
                        + " /></span><span class=\"source\">Quelle:&nbsp;<cite>© Example"
                        + " Photography</cite></span></p>";

        assertThat(BkaWantedProvider.parseDetails(html, "https://www.bka.de/p.html").portrait())
                .isEqualTo(
                        new EntityImage(
                                "https://www.bka.de/a.jpg",
                                null,
                                "https://www.bka.de/p.html",
                                "Example Photography",
                                null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAddCasePageDetailsAndSkipPagesThatFailWhenFetching() throws Exception {
        HttpClient client = mock(HttpClient.class);
        Map<String, HttpResponse<byte[]>> pages = new HashMap<>();
        pages.put(BASE + "CC_BW/DMS/Sachverhalt.html", ok("/de_bka_wanted_detail_dms.html"));
        pages.put(BASE + "OP_EastW/MA/Sachverhalt_MA.html", ok("/de_bka_wanted_detail_ma.html"));
        pages.put(BASE + "NVF/Sachverhalt.html", ok("/de_bka_wanted_detail_nvf.html"));
        pages.put(BASE + "EMW_DM/Sachverhalt.html", ok("/de_bka_wanted_detail_dm.html"));
        HttpResponse<byte[]> list = ok("/de_bka_wanted_sample.html");
        HttpResponse<byte[]> missing = response(404, new byte[0]);
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        when(client.send(requests.capture(), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        call -> {
                            String uri = call.getArgument(0, HttpRequest.class).uri().toString();
                            return uri.equals(LIST) ? list : pages.getOrDefault(uri, missing);
                        });

        List<SanctionedEntity> result = new BkaWantedProvider(URI.create(LIST), client).fetch();

        assertThat(requests.getAllValues()).hasSize(11);
        assertThat(requests.getAllValues())
                .allSatisfy(
                        r ->
                                assertThat(r.headers().firstValue("User-Agent"))
                                        .hasValue("sieve-aml/1.0"));
        SanctionedEntity shchukin = result.get(2);
        assertThat(shchukin.datesOfBirth()).containsExactly(LocalDate.of(1994, 10, 5));
        assertThat(shchukin.nationalities()).containsExactly("russisch");
        assertThat(shchukin.gender()).isEqualTo(Gender.MALE);
        assertThat(shchukin.aliases()).hasSize(5);
        assertThat(shchukin.lastUpdated()).isEqualTo(Instant.parse("2026-03-30T00:00:00Z"));
        assertThat(shchukin.remarks())
                .isEqualTo(
                        "Crime scene: verschiedene, Baden-Württemberg\n"
                                + "Time of offence: spätestens seit Anfang 2019 bis mindestens Juli 2021\n"
                                + "Whereabouts: mutmaßlich Russland");
        assertThat(shchukin.images())
                .extracting(EntityImage::url)
                .containsExactly(BASE + "CC_BW/DMS/Teaser.png?__blob=thumbnail&v=1");
        assertThat(result.get(3).remarks())
                .endsWith("Date of birth: 15.05. / Geburtsjahr unbekannt");
        assertThat(result.get(0).datesOfBirth()).isEmpty();
        assertThat(result.get(0).gender()).isNull();
    }

    @Test
    void shouldFailWhenPageHasNoRows() {
        byte[] html = "<html><body><p>Wartungsarbeiten</p></body></html>".getBytes();

        assertThatThrownBy(() -> new BkaWantedProvider().parseResponse(html))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static BkaWantedProvider.Details details(String name) throws Exception {
        return BkaWantedProvider.parseDetails(
                new String(
                        resource("/de_bka_wanted_detail_" + name + ".html"),
                        StandardCharsets.UTF_8),
                "https://www.bka.de/case.html");
    }

    private static HttpResponse<byte[]> ok(String path) throws Exception {
        return response(200, resource(path));
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status, byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static List<SanctionedEntity> parseSample() throws Exception {
        return new BkaWantedProvider().parseResponse(resource("/de_bka_wanted_sample.html"));
    }

    private static byte[] resource(String path) throws Exception {
        try (InputStream in = BkaWantedProviderTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }
}
