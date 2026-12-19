package dev.sieve.ingest.interpol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InterpolRedNoticesProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldParseNoticesWhenSampleIsRead() throws IOException {
        List<SanctionedEntity> entities = InterpolRedNoticesProvider.parse(sampleNotices());

        // The repeated notice and the one without any name are left out
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "interpol-red-2026-10001",
                        "interpol-red-2025-20002",
                        "interpol-red-2024-30003");

        SanctionedEntity ivan = entities.get(0);
        assertThat(ivan.listSource()).isEqualTo(ListSource.INTERPOL_RED);
        assertThat(ivan.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(ivan.primaryName().fullName()).isEqualTo("IVAN PETROVICH EXAMPLOV");
        assertThat(ivan.primaryName().givenName()).isEqualTo("IVAN PETROVICH");
        assertThat(ivan.primaryName().familyName()).isEqualTo("EXAMPLOV");
        assertThat(ivan.datesOfBirth()).containsExactly(LocalDate.of(1980, 4, 12));
        assertThat(ivan.nationalities()).containsExactly("RU", "UA");
        assertThat(ivan.topics()).containsExactly(RiskTopic.WANTED);
        assertThat(ivan.remarks()).isEqualTo("INTERPOL Red Notice 2026/10001");
        assertThat(ivan.images()).hasSize(1);
        assertThat(ivan.images().get(0).url())
                .isEqualTo(
                        "https://ws-public.interpol.int/notices/v1/red/2026-10001/images/60000001");
        assertThat(ivan.links()).hasSize(1);
    }

    @Test
    void shouldKeepPersonWhenDateOrNationalityIsMissing() throws IOException {
        List<SanctionedEntity> entities = InterpolRedNoticesProvider.parse(sampleNotices());

        SanctionedEntity maria = entities.get(1);
        assertThat(maria.datesOfBirth()).isEmpty();
        assertThat(maria.nationalities()).isEmpty();
        assertThat(maria.images()).isEmpty();
        SanctionedEntity testov = entities.get(2);
        assertThat(testov.primaryName().fullName()).isEqualTo("TESTOV");
        assertThat(testov.nationalities()).containsExactly("SV");
    }

    @Test
    void shouldSplitQueriesWhenAnswerHasMoreThanMaxResults() throws Exception {
        // 400 notices: 300 of nationality RU (150 men aged 30, 150 women aged 40), 100 with no
        // nationality (men aged 50)
        List<JsonNode> all = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            String nat = i < 300 ? "RU" : null;
            String sex = i < 150 || i >= 300 ? "M" : "F";
            int age = i < 150 ? 30 : i < 300 ? 40 : 50;
            ObjectNode n = MAPPER.createObjectNode();
            n.put("entity_id", "2026/" + i);
            n.put("name", "PERSON" + i);
            n.put("nat", nat);
            n.put("sex", sex);
            n.put("age", age);
            all.add(n);
        }
        List<Map<String, String>> asked = new ArrayList<>();
        RedNoticeQueries queries =
                new RedNoticeQueries(
                        query -> {
                            asked.add(query);
                            return answer(all, query);
                        },
                        new String[] {"FR", "RU"});

        List<JsonNode> read = queries.run();

        assertThat(read).hasSize(400);
        assertThat(queries.reportedTotal()).isEqualTo(400);
        // RU has 300, so it is split by sex; each sex then fits
        assertThat(asked).contains(Map.of("nationality", "RU", "sexId", "M"));
        assertThat(asked).doesNotContain(Map.of("nationality", "FR", "sexId", "M"));
        // Men overall are 250, so the second pass splits them by age
        assertThat(asked).contains(Map.of("sexId", "M", "ageMin", "50", "ageMax", "50"));
    }

    @Test
    void shouldFailWhenTooManyQueriesAreRefused() {
        RedNoticeQueries queries =
                new RedNoticeQueries(
                        query -> {
                            if (query.isEmpty()) {
                                ObjectNode first = MAPPER.createObjectNode();
                                first.put("total", 1000);
                                return first;
                            }
                            throw new IOException("status 403");
                        },
                        new String[] {"FR", "RU"});

        assertThatThrownBy(queries::run)
                .isInstanceOf(IOException.class)
                .hasMessageContaining("refused");
    }

    /** What the fake API answers: the matching notices, at most 160 of them, with the total. */
    private static JsonNode answer(List<JsonNode> all, Map<String, String> query) {
        List<JsonNode> matching = new ArrayList<>();
        for (JsonNode n : all) {
            String nat = n.path("nat").isNull() ? null : n.path("nat").asText();
            if (query.containsKey("nationality") && !query.get("nationality").equals(nat)) {
                continue;
            }
            if (query.containsKey("sexId") && !query.get("sexId").equals(n.path("sex").asText())) {
                continue;
            }
            if (query.containsKey("ageMin")
                    && (n.path("age").asInt() < Integer.parseInt(query.get("ageMin"))
                            || n.path("age").asInt() > Integer.parseInt(query.get("ageMax")))) {
                continue;
            }
            matching.add(n);
        }
        ObjectNode answer = MAPPER.createObjectNode();
        answer.put("total", matching.size());
        ArrayNode notices = answer.putObject("_embedded").putArray("notices");
        matching.stream().limit(InterpolRedNoticesProvider.MAX_RESULTS).forEach(notices::add);
        return answer;
    }

    private static List<JsonNode> sampleNotices() throws IOException {
        try (InputStream in =
                InterpolRedNoticesProviderTest.class.getResourceAsStream(
                        "/interpol_red_sample.json")) {
            List<JsonNode> out = new ArrayList<>();
            MAPPER.readTree(in).path("_embedded").path("notices").forEach(out::add);
            return out;
        }
    }
}
