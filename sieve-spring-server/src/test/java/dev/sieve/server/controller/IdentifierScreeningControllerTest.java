package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.mapper.ScreeningMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IdentifierScreeningController.class)
@Import({ScreeningMapper.class, IdentifierScreeningControllerTest.Index.class})
class IdentifierScreeningControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SieveProperties properties;
    @MockitoBean private ScreeningAuditRecorder auditRecorder;

    @TestConfiguration
    static class Index {
        @Bean
        EntityIndex entityIndex() {
            InMemoryEntityIndex index = new InMemoryEntityIndex();
            index.add(vessel());
            return index;
        }
    }

    @Test
    void shouldFindRecordWhenImoNumberMatchesWithoutName() throws Exception {
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.record(any(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(
                        post("/api/v1/screen/identifier")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"identifiers\": [\"IMO 9187629\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(1))
                .andExpect(jsonPath("$.results[0].score").value(1.0))
                .andExpect(jsonPath("$.results[0].matchAlgorithm").value("IDENTIFIER"))
                .andExpect(jsonPath("$.results[0].evidence[0].outcome").value("MATCH"));

        verify(auditRecorder)
                .record(eq("IDENTIFIER"), any(), argThat(s -> s.results().size() == 1));
    }

    @Test
    void shouldReturnNothingWhenTypeOrTopicDoesNotFit() throws Exception {
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.record(any(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(
                        post("/api/v1/screen/identifier")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"identifiers\": [\"9187629\"], \"type\":"
                                                + " \"PASSPORT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(0));
        mockMvc.perform(
                        post("/api/v1/screen/identifier")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"identifiers\": [\"9187629\"], \"topics\":"
                                                + " [\"role.pep\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(0));
    }

    @Test
    void shouldRejectRequestWhenNoIdentifiersGiven() throws Exception {
        mockMvc.perform(
                        post("/api/v1/screen/identifier")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"identifiers\": []}"))
                .andExpect(status().isBadRequest());
    }

    private static SanctionedEntity vessel() {
        NameInfo name =
                new NameInfo(
                        "OCEAN STAR",
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        return new SanctionedEntity(
                "ofac-1",
                EntityType.VESSEL,
                ListSource.OFAC_SDN,
                name,
                null,
                null,
                List.of(new Identifier(IdentifierType.IMO_NUMBER, "9187629", null, null)),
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
                null,
                Instant.now(),
                Set.of(RiskTopic.SANCTION),
                null,
                null);
    }
}
