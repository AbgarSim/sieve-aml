package dev.sieve.server.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.IngestionOrchestrator;
import dev.sieve.ingest.ListProvider;
import dev.sieve.ingest.dataset.DatasetVersions;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DatasetController.class)
@Import(DatasetControllerTest.Beans.class)
class DatasetControllerTest {

    @Autowired private MockMvc mockMvc;

    @TestConfiguration
    static class Beans {
        @Bean
        IngestionOrchestrator ingestionOrchestrator() {
            ListProvider ofac = mock(ListProvider.class);
            when(ofac.source()).thenReturn(ListSource.OFAC_SDN);
            when(ofac.fetch())
                    .thenReturn(List.of(entity("A"), entity("B")))
                    .thenReturn(List.of(entity("A")));
            ListProvider eu = mock(ListProvider.class);
            when(eu.source()).thenReturn(ListSource.EU_CONSOLIDATED);
            when(eu.fetch())
                    .thenThrow(new ListIngestionException("Timed out", ListSource.EU_CONSOLIDATED));
            IngestionOrchestrator orchestrator =
                    new IngestionOrchestrator(List.of(ofac, eu))
                            .withDatasetVersions(new DatasetVersions(null));
            EntityIndex index = new InMemoryEntityIndex();
            orchestrator.ingest(index);
            orchestrator.ingest(index);
            return orchestrator;
        }
    }

    @Test
    void shouldListVersionsNewestFirst() throws Exception {
        mockMvc.perform(get("/api/v1/datasets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].number").value(2))
                .andExpect(jsonPath("$[0].removed").value(1))
                .andExpect(jsonPath("$[0].lists[0]").value("OFAC_SDN"))
                .andExpect(jsonPath("$[1].added").value(2));
    }

    @Test
    void shouldReturnOneVersionWithIds() throws Exception {
        mockMvc.perform(get("/api/v1/datasets/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources.OFAC_SDN.removed[0]").value("B"))
                .andExpect(jsonPath("$.sources.OFAC_SDN.empty").doesNotExist());
        mockMvc.perform(get("/api/v1/datasets/9")).andExpect(status().isNotFound());
    }

    @Test
    void shouldListChangesSinceAVersion() throws Exception {
        mockMvc.perform(get("/api/v1/changes").param("since", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("B"))
                .andExpect(jsonPath("$[0].change").value("REMOVED"))
                .andExpect(jsonPath("$[0].version").value(2));
    }

    @Test
    void shouldListAlerts() throws Exception {
        mockMvc.perform(get("/api/v1/alerts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("EU_CONSOLIDATED"))
                .andExpect(jsonPath("$[0].kind").value("FETCH_FAILED"));
    }

    private static SanctionedEntity entity(String id) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                new NameInfo(
                        "Person " + id,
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
                null,
                null,
                null,
                null,
                null,
                Instant.now());
    }
}
