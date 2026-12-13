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
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.mapper.ScreeningMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ScreeningController.class)
@Import(ScreeningMapper.class)
class ScreeningControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private MatchEngine matchEngine;
    @MockitoBean private EntityIndex entityIndex;
    @MockitoBean private SieveProperties properties;
    @MockitoBean private ScreeningAuditRecorder auditRecorder;

    @Test
    void shouldStoreScreeningInAuditTrailAndReturnItsId() throws Exception {
        SanctionedEntity entity = createEntity("1", "DOE, John");
        UUID auditId = UUID.randomUUID();
        when(matchEngine.screen(any(), any()))
                .thenReturn(List.of(new MatchResult(entity, 0.95, "primaryName", "JARO_WINKLER")));
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.record(eq("NAME"), any(), any())).thenReturn(Optional.of(auditId));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("X-Sieve-Actor", "analyst-7")
                                .header("X-Sieve-Reference", "CUST-42")
                                .content(
                                        """
                                        {"name": "John Doe", "threshold": 0.75}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditId").value(auditId.toString()));

        verify(auditRecorder)
                .record(
                        eq("NAME"),
                        argThat(
                                c ->
                                        "analyst-7".equals(c.actor())
                                                && "CUST-42".equals(c.reference())),
                        argThat(
                                sc ->
                                        sc.query().equals("John Doe")
                                                && sc.threshold() == 0.75
                                                && sc.results().size() == 1));
    }

    @Test
    void shouldLeaveOutAuditIdWhenTheTrailCannotStoreIt() throws Exception {
        when(matchEngine.screen(any(), any())).thenReturn(List.of());
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.record(any(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"Nobody\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditId").doesNotExist());
    }

    @Test
    void shouldGiveEachBatchResultItsAuditId() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(matchEngine.screen(any(), any())).thenReturn(List.of());
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.recordAll(eq("BATCH_NAME"), any(), any(), any()))
                .thenReturn(List.of(first, second));

        mockMvc.perform(
                        post("/api/v1/screen/batch")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"requests": [{"name": "A B"}, {"name": "C D"}]}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].auditId").value(first.toString()))
                .andExpect(jsonPath("$.results[1].auditId").value(second.toString()));
    }

    @Test
    void shouldReturnMatchesWhenScreening() throws Exception {
        SanctionedEntity entity = createEntity("1", "DOE, John");
        MatchResult matchResult = new MatchResult(entity, 0.95, "primaryName", "JARO_WINKLER");

        when(matchEngine.screen(any(), any())).thenReturn(List.of(matchResult));
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "John Doe", "threshold": 0.75}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("John Doe"))
                .andExpect(jsonPath("$.results").isArray())
                .andExpect(jsonPath("$.results[0].score").value(0.95))
                .andExpect(jsonPath("$.results[0].entity.id").value("1"));
    }

    @Test
    void shouldPassFactsBeyondTheNameAndReturnEvidence() throws Exception {
        SanctionedEntity entity = createEntity("1", "DOE, John");
        MatchResult matchResult =
                new MatchResult(
                        entity,
                        0.94,
                        "primaryName",
                        "JARO_WINKLER",
                        0.9,
                        List.of(
                                new FieldMatch(
                                        "dateOfBirth", FieldMatch.Outcome.MATCH, "1970-05-12")));

        when(matchEngine.screen(
                        argThat(
                                r ->
                                        r != null
                                                && r.criteria().dateOfBirth().isPresent()
                                                && r.criteria().identifiers().equals(List.of("AB1"))
                                                && r.criteria().country().orElse("").equals("GB")),
                        any()))
                .thenReturn(List.of(matchResult));
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "John Doe", "dateOfBirth": "1970",
                                         "country": "GB", "identifiers": ["AB1"]}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].score").value(0.94))
                .andExpect(jsonPath("$.results[0].nameScore").value(0.9))
                .andExpect(jsonPath("$.results[0].evidence[0].field").value("dateOfBirth"))
                .andExpect(jsonPath("$.results[0].evidence[0].outcome").value("MATCH"));
    }

    @Test
    void shouldLeaveNameOnlyResponsesWithoutEvidenceFields() throws Exception {
        SanctionedEntity entity = createEntity("1", "DOE, John");
        when(matchEngine.screen(any(), any()))
                .thenReturn(List.of(new MatchResult(entity, 0.95, "primaryName", "JARO_WINKLER")));
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"John Doe\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].nameScore").doesNotExist())
                .andExpect(jsonPath("$.results[0].evidence").doesNotExist());
    }

    @Test
    void shouldReturn400WhenDateOfBirthIsNotADate() throws Exception {
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"John Doe\", \"dateOfBirth\": \"May 1970\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnEmptyResultsWhenNoMatches() throws Exception {
        when(matchEngine.screen(any(), any())).thenReturn(List.of());
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "Nobody Matching", "threshold": 0.80}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMatches").value(0))
                .andExpect(jsonPath("$.results").isEmpty());
    }

    @Test
    void shouldReturn400WhenNameIsBlank() throws Exception {
        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "", "threshold": 0.80}
                                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn400WhenNameIsMissing() throws Exception {
        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"threshold": 0.80}
                                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn400WhenThresholdExceedsBounds() throws Exception {
        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "John Doe", "threshold": 1.5}
                                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldPassTopicsAndReturnContributionsWhenGiven() throws Exception {
        SanctionedEntity entity = createEntity("1", "DOE, John");
        when(matchEngine.screen(any(), any()))
                .thenReturn(
                        List.of(
                                new MatchResult(
                                        entity,
                                        0.94,
                                        "primaryName",
                                        "JARO_WINKLER",
                                        0.9,
                                        List.of(
                                                new FieldMatch(
                                                        "dateOfBirth",
                                                        FieldMatch.Outcome.MATCH,
                                                        "1970-05-12",
                                                        0.04)))));
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));
        when(auditRecorder.record(any(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name": "John Doe", "dateOfBirth": "1970-05-12",
                                         "topics": ["SANCTION", "role.pep"]}
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].evidence[0].contribution").value(0.04));

        verify(matchEngine)
                .screen(
                        argThat(
                                r ->
                                        r.topics()
                                                .equals(
                                                        java.util.Set.of(
                                                                dev.sieve.core.model.RiskTopic
                                                                        .SANCTION,
                                                                dev.sieve.core.model.RiskTopic
                                                                        .PEP))),
                        any());
    }

    @Test
    void shouldRejectRequestWhenTopicIsUnknown() throws Exception {
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, null));

        mockMvc.perform(
                        post("/api/v1/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"X\", \"topics\": [\"pirates\"]}"))
                .andExpect(status().isBadRequest());
    }

    private static SanctionedEntity createEntity(String id, String name) {
        NameInfo primaryName =
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                primaryName,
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
