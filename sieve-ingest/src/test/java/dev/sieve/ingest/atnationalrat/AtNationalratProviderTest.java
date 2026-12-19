package dev.sieve.ingest.atnationalrat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AtNationalratProviderTest {

    // Eight of the 183 members the filter API returned on 2026-12-19 for the query the members
    // page shows (Nationalrat, current period, members in office).
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] json;
        try (InputStream in =
                AtNationalratProviderTest.class.getResourceAsStream(
                        "/at_nationalrat_sample.json")) {
            json = in.readAllBytes();
        }
        entities = provider().parseResponse(json);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static AtNationalratProvider provider() {
        return new AtNationalratProvider(
                URI.create("http://localhost/Filter/api/json/post"), HttpClient.newHttpClient());
    }

    @Test
    void shouldReadEveryMemberWithGivenNameFirst() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Lisa Aldali",
                        "Katrin Auer",
                        "Petra Bayr",
                        "Dagmar Belakowitsch",
                        "Juliane Bogner-Strauß",
                        "Antonio Della Rossa",
                        "Veit Valentin Dengler",
                        "Meri Disoski");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("AT");
                        });
    }

    @Test
    void shouldUseThePersonNumberForIdAndLink() {
        SanctionedEntity member = byName.get("Lisa Aldali");
        assertThat(member.id()).isEqualTo("at-nr-38385");
        assertThat(member.links()).hasSize(1);
        assertThat(member.links().get(0).url())
                .isEqualTo("https://www.parlament.gv.at/person/38385");
        assertThat(member.links().get(0).kind()).isEqualTo(LinkKind.SOURCE_PAGE);
    }

    @Test
    void shouldSplitNamesAndKeepDegreesAsTitle() {
        SanctionedEntity member = byName.get("Juliane Bogner-Strauß");
        assertThat(member.primaryName().givenName()).isEqualTo("Juliane");
        assertThat(member.primaryName().familyName()).isEqualTo("Bogner-Strauß");
        assertThat(member.primaryName().title()).isEqualTo("Mag. Dr.");
        assertThat(byName.get("Petra Bayr").primaryName().title()).isEqualTo("MA MLS");
        assertThat(byName.get("Lisa Aldali").primaryName().title()).isNull();
        assertThat(byName.get("Antonio Della Rossa").primaryName().familyName())
                .isEqualTo("Della Rossa");
    }

    @Test
    void shouldDescribeClubConstituencyAndState() {
        assertThat(byName.get("Katrin Auer").remarks())
                .isEqualTo(
                        "Member of the Nationalrat (Austria); club: Die Sozialdemokratische"
                                + " Parlamentsfraktion - Klub der sozialdemokratischen Abgeordneten"
                                + " zum Nationalrat, Bundesrat und Europäischen Parlament (SPÖ);"
                                + " constituency: 4D Traunviertel; federal state: Oberösterreich");
        assertThat(byName.get("Lisa Aldali").remarks())
                .isEqualTo(
                        "Member of the Nationalrat (Austria); club: NEOS Parlamentsklub (NEOS);"
                                + " constituency: B Bundeswahlvorschlag");
        assertThat(byName.get("Veit Valentin Dengler").remarks())
                .contains("club: ohne Klubzugehörigkeit (OK)");
    }

    @Test
    void shouldPostTheFilterTheMembersPageShows() {
        HttpRequest request =
                provider()
                        .buildRequest(
                                HttpClient.newHttpClient(),
                                HttpRequest.newBuilder(URI.create("http://localhost/")));
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.headers().firstValue("Content-Type")).contains("application/json");
        assertThat(AtNationalratProvider.FILTER)
                .contains("\"NRBR\":[\"NR\"]")
                .contains("\"GP\":[\"AKT\"]");
    }

    @Test
    void shouldFailWhenTheApiChanges() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "{\"header\":[],\"rows\":[]}"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no 'Name' column");
    }
}
