package dev.sieve.ingest.kgkenesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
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

class KgJogorkuKeneshProviderTest {

    private static final String LIST = "https://kenesh.kg/api/deputies";

    private static byte[] resource() throws Exception {
        try (InputStream in =
                KgJogorkuKeneshProviderTest.class.getResourceAsStream(
                        "/kg_jogorku_kenesh_sample.json")) {
            return in.readAllBytes();
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return KgJogorkuKeneshProvider.parse(List.of(new ObjectMapper().readTree(resource())));
    }

    @Test
    void shouldReadEveryDeputyWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "kg-dep-403", "kg-dep-404", "kg-dep-417", "kg-dep-414", "kg-dep-435");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("KG");
                        });
    }

    @Test
    void shouldMapADeputyWhenTheRecordHasFullNameAndGender() throws Exception {
        SanctionedEntity d = sample().get(1);

        assertThat(d.primaryName().fullName()).isEqualTo("Абдибаева Айсаракан Нышановна");
        assertThat(d.primaryName().givenName()).isEqualTo("Айсаракан");
        assertThat(d.primaryName().familyName()).isEqualTo("Абдибаева");
        assertThat(d.primaryName().middleName()).isEqualTo("Нышановна");
        assertThat(d.primaryName().script()).isEqualTo(ScriptType.CYRILLIC);
        assertThat(d.gender()).isEqualTo(Gender.FEMALE);
        assertThat(d.remarks())
                .isEqualTo(
                        "Deputy, Jogorku Kenesh of the Kyrgyz Republic;"
                                + " group: Депутатская группа «Ынтымак - Мекенчил»;"
                                + " committee: Комитет по финансам, бюджету, предпринимательству"
                                + " и развитию конкуренции;"
                                + " constituency: № 15 көп мандаттуу шайлоо округу");
    }

    @Test
    void shouldNameTheOfficeAndGroupRoleWhenTheDeputyHoldsThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).remarks())
                .startsWith(
                        "Deputy, Jogorku Kenesh of the Kyrgyz Republic;"
                                + " office: First Deputy Chairman; group:");
        assertThat(entities.get(3).remarks())
                .contains("; group: Депутатская группа «Элдик» (head);");
        assertThat(entities.get(4).remarks())
                .contains("; group: Депутатская группа «Ала-Тоо» (deputy head);");
        assertThat(entities.get(0).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRequestEveryPageWhenTheAnswerIsPaged() throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> first = response(resource());
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        when(client.send(requests.capture(), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        call -> {
                            String uri = call.getArgument(0, HttpRequest.class).uri().toString();
                            if (uri.equals(LIST)) {
                                return first;
                            }
                            String page = uri.substring(uri.indexOf("page=") + 5);
                            return response(
                                    ("{\"content\":[{\"id\":9"
                                                    + page
                                                    + ",\"status\":true,\"lastName\":\"Тест\","
                                                    + "\"firstName\":\"Деп"
                                                    + page
                                                    + "\"}],\"page\":{\"totalPages\":5}}")
                                            .getBytes(StandardCharsets.UTF_8));
                        });

        List<SanctionedEntity> result =
                new KgJogorkuKeneshProvider(URI.create(LIST), client).fetch();

        assertThat(requests.getAllValues())
                .extracting(r -> r.uri().toString())
                .contains(LIST + "?page=1", LIST + "?page=2", LIST + "?page=3", LIST + "?page=4")
                .doesNotContain(LIST + "?page=5");
        assertThat(result).hasSize(9);
        assertThat(result.get(8).id()).isEqualTo("kg-dep-94");
    }

    @Test
    void shouldFailWhenThePagesHoldNoDeputies() {
        assertThatThrownBy(
                        () ->
                                KgJogorkuKeneshProvider.parse(
                                        List.of(
                                                new ObjectMapper()
                                                        .readTree("{\"content\":[],\"page\":{}}"))))
                .isInstanceOf(ListIngestionException.class);
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }
}
