package dev.sieve.ingest.eu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Sample tests for the two-step EU Sanctions Map API: one regime index request followed by one
 * detail request per regime. The fixture data is fictional and follows the fields read by the
 * provider; no network access is used.
 */
class EuSanctionsMapProviderTest {

    private static final URI BASE = URI.create("https://example.test/api/v1/regime");

    @Test
    void shouldParseMembersFromAllRegimesAndSkipFsdEntries() throws Exception {
        EuSanctionsMapProvider provider =
                new EuSanctionsMapProvider(
                        BASE,
                        client(
                                Map.of(
                                        BASE.toString(),
                                        response(200, resource("/eu_sanctions_map_regimes.json")),
                                        BASE + "/1",
                                        response(200, resource("/eu_sanctions_map_regime_1.json")),
                                        BASE + "/2",
                                        response(
                                                200,
                                                resource("/eu_sanctions_map_regime_2.json")))));

        List<SanctionedEntity> entities = provider.fetch();

        assertThat(provider.source()).isEqualTo(ListSource.EU_SANCTIONS_MAP);
        assertThat(entities).hasSize(3);
        assertThat(entities)
                .extracting(entity -> entity.primaryName().fullName())
                .containsExactly("Alexei Petrov", "Example Trading LLC", "Belarus Example Company");

        SanctionedEntity individual = entities.get(0);
        assertThat(individual.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(individual.listSource()).isEqualTo(ListSource.EU_SANCTIONS_MAP);
        assertThat(individual.id()).startsWith("eu-map-").endsWith("-2022-03-01");
        assertThat(individual.primaryName().nameType()).isEqualTo(NameType.PRIMARY);
        assertThat(individual.aliases())
                .extracting(NameInfo::fullName, NameInfo::nameType)
                .containsExactly(tuple("Alexey Petrov", NameType.AKA));
        assertThat(individual.programs())
                .singleElement()
                .satisfies(
                        program -> {
                            assertThat(program.code()).isEqualTo("RUSSIA");
                            assertThat(program.source()).isEqualTo(ListSource.EU_SANCTIONS_MAP);
                        });

        SanctionedEntity company = entities.get(1);
        assertThat(company.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(company.id()).startsWith("eu-map-").endsWith("-2022-03-02");
        assertThat(company.programs()).extracting(SanctionsProgram::code).containsExactly("RUSSIA");

        SanctionedEntity regimeTwoCompany = entities.get(2);
        assertThat(regimeTwoCompany.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(regimeTwoCompany.id()).startsWith("eu-map-").endsWith("-2023-04-05");
        assertThat(regimeTwoCompany.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("BELARUS");

        assertThat(provider.metadata().entityCount()).isEqualTo(3);
        assertThat(provider.metadata().source()).isEqualTo(ListSource.EU_SANCTIONS_MAP);
        assertThat(provider.metadata().lastFetched()).isNotNull();
    }

    @Test
    void shouldKeepOtherRegimesWhenOneDetailRequestFails() throws Exception {
        EuSanctionsMapProvider provider =
                new EuSanctionsMapProvider(
                        BASE,
                        client(
                                Map.of(
                                        BASE.toString(),
                                        response(200, resource("/eu_sanctions_map_regimes.json")),
                                        BASE + "/1",
                                        response(200, resource("/eu_sanctions_map_regime_1.json")),
                                        BASE + "/2",
                                        response(500, new byte[0]))));

        List<SanctionedEntity> entities = provider.fetch();

        assertThat(entities)
                .extracting(entity -> entity.primaryName().fullName())
                .containsExactly("Alexei Petrov", "Example Trading LLC");
    }

    @SuppressWarnings("unchecked")
    private static HttpClient client(Map<String, HttpResponse<byte[]>> answers) throws Exception {
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        invocation ->
                                answers.getOrDefault(
                                        invocation
                                                .getArgument(0, HttpRequest.class)
                                                .uri()
                                                .toString(),
                                        response(404, new byte[0])));
        return client;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status, byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = EuSanctionsMapProviderTest.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Missing test resource: " + name);
            }
            return in.readAllBytes();
        }
    }
}
