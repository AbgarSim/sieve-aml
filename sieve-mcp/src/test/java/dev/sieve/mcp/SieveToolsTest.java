package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The tools against the dashboard's sample snapshot. */
class SieveToolsTest {

    static final Path SAMPLE = Path.of("..", "dashboard", "sample");

    private static SieveTools tools;
    private static ObjectMapper mapper;

    @BeforeAll
    static void load() {
        mapper = SieveMcpServer.mapper();
        SieveData data =
                new SieveData(
                        new DirectoryDataSource(SAMPLE),
                        mapper,
                        Duration.ofHours(6),
                        Clock.systemUTC());
        tools = new SieveTools(data, mapper);
    }

    private static JsonNode json(Object value) {
        return mapper.valueToTree(value);
    }

    @Test
    void shouldFindListedPersonWithEvidenceWhenDetailsGiven() {
        JsonNode out =
                json(
                        tools.screenName(
                                Map.of(
                                        "name", "Viktor Dubrovin",
                                        "dateOfBirth", "1968-03-14",
                                        "country", "Russia")));

        assertThat(out.path("nameOnly").asBoolean()).isFalse();
        assertThat(out.path("data").path("generatedAt").asText()).isEqualTo("2026-10-02T03:04:12Z");
        JsonNode top = out.path("candidates").get(0);
        assertThat(top.path("name").asText()).isEqualTo("Viktor Anatolyevich Dubrovin");
        assertThat(top.path("score").asDouble()).isGreaterThanOrEqualTo(0.95);
        assertThat(top.path("evidence").findValuesAsText("outcome")).containsOnly("MATCH");
        assertThat(top.path("alsoListedAs")).isNotEmpty();
        assertThat(top.path("matchedName").asText()).isNotBlank();
    }

    @Test
    void shouldWarnWhenOnlyTheNameIsGiven() {
        JsonNode out = json(tools.screenName(Map.of("name", "Viktor Dubrovin")));

        assertThat(out.path("nameOnly").asBoolean()).isTrue();
        assertThat(out.path("note").asText()).contains("name alone");
        assertThat(out.path("threshold").asDouble()).isEqualTo(0.80);
    }

    @Test
    void shouldLowerScoreWhenDateOfBirthConflicts() {
        JsonNode same =
                json(
                        tools.screenName(
                                Map.of("name", "Viktor Dubrovin", "dateOfBirth", "1968-03-14")));
        JsonNode other =
                json(
                        tools.screenName(
                                Map.of("name", "Viktor Dubrovin", "dateOfBirth", "1990-01-01")));

        double matching = same.path("candidates").get(0).path("score").asDouble();
        double conflicting =
                other.path("candidates").isEmpty()
                        ? 0
                        : other.path("candidates").get(0).path("score").asDouble();
        assertThat(conflicting).isLessThan(matching);
    }

    @Test
    void shouldOnlyScreenNamedListsWhenListsGiven() {
        JsonNode out =
                json(
                        tools.screenName(
                                Map.of("name", "Viktor Dubrovin", "lists", List.of("uk-hmt"))));

        assertThat(out.path("candidates").findValuesAsText("list")).containsOnly("UK_HMT");
    }

    @Test
    void shouldRejectCallWhenNameMissing() {
        assertThatThrownBy(() -> tools.screenName(Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'name' is required");
    }

    @Test
    void shouldScreenEachNameAndReportBadRowsWhenBatchGiven() {
        JsonNode out =
                json(
                        tools.screenNames(
                                Map.of(
                                        "items",
                                        List.of(
                                                Map.of("name", "Viktor Dubrovin"),
                                                Map.of("name", "Nobody Atall Xyzzy"),
                                                Map.of("name", "Someone", "gender", "unknown")))));

        assertThat(out.path("screened").asInt()).isEqualTo(3);
        assertThat(out.path("withCandidates").asInt()).isEqualTo(1);
        assertThat(out.path("results").get(1).path("candidatesFound").asInt()).isZero();
        assertThat(out.path("results").get(2).path("error").asText()).contains("gender");
    }

    @Test
    void shouldRejectBatchWhenTooLarge() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i <= SieveTools.MAX_BATCH; i++) {
            items.add(Map.of("name", "Name " + i));
        }
        assertThatThrownBy(() -> tools.screenNames(Map.of("items", items)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At most");
    }

    @Test
    void shouldReturnFullRecordAndOtherListsWhenKeyGiven() throws Exception {
        JsonNode out = json(tools.getEntity(Map.of("key", "EU_CONSOLIDATED/SV-1A2B3C")));

        assertThat(out.path("record").path("primaryName").path("fullName").asText())
                .isEqualTo("Viktor Anatolyevich Dubrovin");
        assertThat(out.path("record").path("firstSeen").asText()).isNotBlank();
        assertThat(out.path("sameEntityOnOtherLists").findValuesAsText("list"))
                .contains("OFAC_SDN", "UK_HMT");
        assertThat(out.path("news").path("status").asText()).startsWith("UNVERIFIED");
        assertThat(out.has("pageUrl")).isFalse();
    }

    @Test
    void shouldRejectUnknownKey() {
        assertThatThrownBy(() -> tools.getEntity(Map.of("key", "OFAC_SDN/nope")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No published record");
    }

    @Test
    void shouldFollowLinksToSecondLevelWhenDepthTwo() throws Exception {
        JsonNode one =
                json(tools.getAssociations(Map.of("key", "EU_CONSOLIDATED/SV-1A2B3C", "depth", 1)));
        JsonNode two =
                json(tools.getAssociations(Map.of("key", "EU_CONSOLIDATED/SV-1A2B3C", "depth", 2)));

        assertThat(one.path("links")).isNotEmpty();
        assertThat(one.path("links").findValuesAsText("relation")).contains("FAMILY");
        assertThat(two.path("links").size()).isGreaterThanOrEqualTo(one.path("links").size());
    }

    @Test
    void shouldFilterListsByJurisdiction() throws Exception {
        JsonNode out = json(tools.listSources(Map.of("jurisdiction", "us")));

        assertThat(out.path("sources").findValuesAsText("list"))
                .containsExactly("OFAC_SDN", "OFAC_NONSDN", "US_TRADE_CSL");
    }

    @Test
    void shouldCountListsThatDidNotLoad() throws Exception {
        JsonNode out = json(tools.listSources(Map.of()));

        assertThat(out.path("notLoaded").asInt()).isEqualTo(1);
    }

    @Test
    void shouldKeepOnlyOneListsChangesWhenListGiven() throws Exception {
        JsonNode out = json(tools.recentChanges(Map.of("since", "2026-09-01", "list", "OFAC_SDN")));

        assertThat(out.path("nights").size()).isEqualTo(6);
        for (JsonNode night : out.path("nights")) {
            for (String kind : List.of("added", "removed", "changed")) {
                assertThat(night.path(kind).path("records").findValuesAsText("k"))
                        .allMatch(k -> k.startsWith("OFAC_SDN/"));
            }
        }
    }

    @Test
    void shouldRejectBadDate() {
        assertThatThrownBy(() -> tools.recentChanges(Map.of("since", "yesterday")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("YYYY-MM-DD");
    }

    @Test
    void shouldFindEnforcementActionsByPartyAndMarkUnverifiedMaterial() throws Exception {
        JsonNode out =
                json(
                        tools.searchEnforcement(
                                Map.of("party", "example bank", "includeUnverified", true)));

        assertThat(out.path("actionsFound").asInt()).isEqualTo(1);
        assertThat(out.path("actions").get(0).path("source").asText()).isEqualTo("OFAC");
        assertThat(out.path("unverified").path("status").asText()).startsWith("UNVERIFIED");
    }

    @Test
    void shouldSortEnforcementActionsNewestFirst() throws Exception {
        JsonNode out = json(tools.searchEnforcement(Map.of("country", "IR")));

        List<String> dates = out.path("actions").findValuesAsText("date");
        assertThat(dates).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(dates).hasSize(4);
    }
}
