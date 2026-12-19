package dev.sieve.ingest.nlpolitie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.net.URLDecoder;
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

class NlMostWantedProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String API = "https://www.politie.nl/hl-content";
    private static final String SITE = "https://www.politie.nl/en";

    @Test
    void shouldReadEveryPersonOnPageAsWantedIndividual() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Jos Leijdekkers",
                        "Aleksandar Cenic",
                        "Aleksandar Stojiljkovic",
                        "Bratislav Stojanovic",
                        "Dusko Dimitrijevic",
                        "Ninoslava Jovic",
                        "Jian Xia",
                        "Sami Bekal Bounouare",
                        "Fahd el Kandoussi");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource()).isEqualTo(ListSource.NL_MOST_WANTED);
                            assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
                            assertThat(e.id()).matches("nl-politie-[0-9a-f]{12}");
                        });
    }

    @Test
    void shouldKeepPhotoLinkLastSeenPlaceAndUpdateDate() throws Exception {
        SanctionedEntity cenic = parseSample().get(1);

        assertThat(cenic.images())
                .containsExactly(
                        new EntityImage(
                                "https://www.politie.nl/binaries/content/gallery/politie/gezocht/voortvluchtigen/nationale-opsporingslijst/tefaf/20fd6f0f-ded4-4c38-bf9b-998c94ed22e4.png",
                                "https://www.politie.nl/binaries/thumbnail/content/gallery/politie/gezocht/voortvluchtigen/nationale-opsporingslijst/tefaf/20fd6f0f-ded4-4c38-bf9b-998c94ed22e4.png",
                                SITE + "/wanted/fugitives/2026/juli/aleksandar-cenic",
                                "Politie",
                                null));
        assertThat(cenic.links())
                .containsExactly(
                        new EntityLink(
                                SITE + "/wanted/fugitives/2026/juli/aleksandar-cenic",
                                "Politie most wanted page",
                                LinkKind.SOURCE_PAGE,
                                null));
        assertThat(cenic.remarks()).isEqualTo("Last seen in: Belgrade (Serbia)");
        assertThat(cenic.lastUpdated()).isEqualTo(Instant.ofEpochMilli(1793264400000L));
        assertThat(parseSample().get(7).remarks()).isNull();
    }

    @Test
    void shouldTurnBracketedNicknamesIntoAliasesAndSkipSlashVariants() throws Exception {
        SanctionedEntity jos = parseSample().get(0);

        assertThat(jos.aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(tuple("Bolle Jos", NameStrength.STRONG));
    }

    @Test
    void shouldReadPersonalDetailsFromCasePage() throws Exception {
        NlMostWantedProvider.Details sami = details("sami-bekal-bounouare");

        assertThat(sami.datesOfBirth()).containsExactly(LocalDate.of(1997, 9, 28));
        assertThat(sami.placesOfBirth()).containsExactly("Palma (Spain)");
        assertThat(sami.nationalities()).containsExactly("Spanish", "Moroccan");
        assertThat(sami.gender()).isEqualTo(Gender.MALE);
        assertThat(sami.aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(
                        tuple("Colomo", NameStrength.WEAK),
                        tuple("Pacho", NameStrength.WEAK),
                        tuple("Pachito", NameStrength.WEAK),
                        tuple("Swilleh", NameStrength.WEAK));
        assertThat(sami.solved()).isFalse();
    }

    @Test
    void shouldReadAlsoKnownAsAndGenderLabel() throws Exception {
        assertThat(details("jos-leijdekkers").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bolle Jos", "Omar Sharif", "Umar Sherrif");
        assertThat(details("04-jian-xia").gender()).isEqualTo(Gender.MALE);
        assertThat(details("aleksandar-cenic").nationalities()).containsExactly("Serbian");
    }

    @Test
    void shouldReadBirthDateWrittenWithSpaces() throws Exception {
        assertThat(details("shahin-gheiybe").datesOfBirth())
                .containsExactly(LocalDate.of(1983, 8, 28));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReadEveryPageAndAddCasePageDetails() throws Exception {
        HttpClient client = mock(HttpClient.class);
        Map<String, String> files = new HashMap<>();
        files.put("/wanted/most-wanted-list?page=1", "/nl_most_wanted_sample.json");
        files.put("/wanted/most-wanted-list?page=2", "/nl_most_wanted_page2.json");
        files.put("/wanted/most-wanted-list?page=3", "/nl_most_wanted_page3.json");
        for (String slug :
                List.of(
                        "2022/september/jos-leijdekkers",
                        "2026/juli/aleksandar-cenic",
                        "2010/december/04-jian-xia",
                        "2024/november/sami-bekal-bounouare",
                        "2019/maart/shahin-gheiybe",
                        "2019/juni/igor-vsevolodovich-girkin")) {
            files.put(
                    "/wanted/fugitives/" + slug,
                    "/nl_most_wanted_detail_"
                            + slug.substring(slug.lastIndexOf('/') + 1)
                            + ".json");
        }
        Map<String, HttpResponse<byte[]>> answers = new HashMap<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            answers.put(file.getKey(), response(200, resource(file.getValue())));
        }
        HttpResponse<byte[]> missing = response(404, new byte[0]);
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        when(client.send(requests.capture(), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        call -> {
                            URI uri = call.getArgument(0, HttpRequest.class).uri();
                            String query =
                                    URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
                            return answers.getOrDefault(
                                    query.substring(query.indexOf("url=") + 4), missing);
                        });

        List<SanctionedEntity> result = new NlMostWantedProvider(URI.create(API), client).fetch();

        // Three list pages, 22 case pages, then the first page again as the download.
        assertThat(requests.getAllValues()).hasSize(26);
        assertThat(requests.getAllValues().get(0).uri().toString())
                .isEqualTo(API + "?locale=en&url=%2Fwanted%2Fmost-wanted-list%3Fpage%3D1");
        assertThat(requests.getAllValues())
                .allSatisfy(
                        r ->
                                assertThat(r.headers().firstValue("User-Agent"))
                                        .hasValue("sieve-aml/1.0"));
        assertThat(result).hasSize(22);
        assertThat(result).extracting(SanctionedEntity::id).doesNotHaveDuplicates();

        SanctionedEntity girkin =
                result.stream()
                        .filter(e -> e.primaryName().fullName().equals("Igor Vsevolodovich Girkin"))
                        .findFirst()
                        .orElseThrow();
        assertThat(girkin.aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(
                        tuple("Strelkov", NameStrength.WEAK), tuple("Perviy", NameStrength.WEAK));
        assertThat(girkin.datesOfBirth()).containsExactly(LocalDate.of(1970, 12, 17));
        assertThat(girkin.nationalities()).containsExactly("Russian");
        assertThat(girkin.lastUpdated()).isNotNull();

        SanctionedEntity jos = result.get(0);
        assertThat(jos.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bolle Jos", "Omar Sharif", "Umar Sherrif");
        assertThat(jos.datesOfBirth()).containsExactly(LocalDate.of(1991, 7, 1));
        assertThat(result.get(8).datesOfBirth()).isEmpty();
    }

    @Test
    void shouldFailWhenAnswerHasNoList() {
        byte[] json = "{\"page\":{\"x\":{\"type\":\"component\"}}}".getBytes();

        assertThatThrownBy(() -> new NlMostWantedProvider().parseResponse(json))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout");
    }

    private static NlMostWantedProvider.Details details(String slug) throws Exception {
        return NlMostWantedProvider.parseDetails(
                MAPPER.readTree(resource("/nl_most_wanted_detail_" + slug + ".json")));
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
        return new NlMostWantedProvider().parseResponse(resource("/nl_most_wanted_sample.json"));
    }

    private static byte[] resource(String path) throws Exception {
        try (InputStream in = NlMostWantedProviderTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }
}
