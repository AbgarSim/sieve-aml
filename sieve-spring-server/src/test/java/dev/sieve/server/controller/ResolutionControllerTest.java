package dev.sieve.server.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.core.resolution.ResolutionDecisionStore;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import dev.sieve.match.resolution.EntityResolutionService;
import dev.sieve.match.resolution.EntityResolver;
import dev.sieve.server.mapper.ScreeningMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ResolutionController.class)
@Import({ScreeningMapper.class, ResolutionControllerTest.Beans.class})
class ResolutionControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityResolutionService service;

    @TestConfiguration
    static class Beans {
        @Bean
        EntityIndex entityIndex() {
            InMemoryEntityIndex index = new InMemoryEntityIndex();
            index.addAll(
                    List.of(
                            person("ofac-sdn-1", ListSource.OFAC_SDN),
                            person("eu-1", ListSource.EU_CONSOLIDATED)));
            return index;
        }

        @Bean
        DeduplicationIndex entityResolution() {
            return new DeduplicationIndex();
        }

        @Bean(destroyMethod = "close")
        EntityResolutionService service(EntityIndex index, DeduplicationIndex resolution) {
            EntityResolutionService service =
                    new EntityResolutionService(
                            index,
                            new EntityResolver(new SimilarityDeduplicator()),
                            ResolutionDecisionStore.inMemory(),
                            resolution);
            service.resolveNow();
            return service;
        }
    }

    @Test
    void shouldShowRecordsOfBothListsAsOneEntity() throws Exception {
        mockMvc.perform(get("/api/v1/resolution/entities/eu-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedId").value("entity-ofac-sdn-1"))
                .andExpect(jsonPath("$.records.length()").value(2));
        mockMvc.perform(get("/api/v1/resolution/entities/nope")).andExpect(status().isNotFound());
    }

    @Test
    void shouldSplitEntityWhenDecidedAndJoinAgainWhenWithdrawn() throws Exception {
        String body =
                mockMvc.perform(
                                post("/api/v1/resolution/decisions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .header("X-Sieve-Actor", "analyst-7")
                                        .content(
                                                """
                                                {"kind": "split", "entityId": "ofac-sdn-1",
                                                 "otherEntityId": "eu-1", "note": "different"}
                                                """))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.kind").value("SPLIT"))
                        .andExpect(jsonPath("$.decidedBy").value("analyst-7"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        service.resolveNow();
        mockMvc.perform(get("/api/v1/resolution/entities/eu-1"))
                .andExpect(jsonPath("$.resolvedId").value("entity-eu-1"))
                .andExpect(jsonPath("$.decisions.length()").value(1));

        String id = JsonPath.read(body, "$.id");
        mockMvc.perform(delete("/api/v1/resolution/decisions/" + id))
                .andExpect(status().isNoContent());
        service.resolveNow();
        mockMvc.perform(get("/api/v1/resolution/entities/eu-1"))
                .andExpect(jsonPath("$.resolvedId").value("entity-ofac-sdn-1"));
        mockMvc.perform(delete("/api/v1/resolution/decisions/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectDecisionWhenKindIsUnknown() throws Exception {
        mockMvc.perform(
                        post("/api/v1/resolution/decisions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"kind\": \"maybe\", \"entityId\": \"a\","
                                                + " \"otherEntityId\": \"b\"}"))
                .andExpect(status().isBadRequest());
    }

    private static SanctionedEntity person(String id, ListSource source) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                source,
                new NameInfo(
                        "Ivan PETROV",
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                List.of(LocalDate.of(1970, 5, 12)),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH,
                Set.of(RiskTopic.SANCTION),
                null,
                null);
    }
}
