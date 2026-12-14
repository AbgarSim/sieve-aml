package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.decision.AlertDecision;
import dev.sieve.server.decision.AlertDecisionStore;
import dev.sieve.server.decision.AlertDecisions;
import dev.sieve.server.decision.DecisionReview;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(DecisionController.class)
class DecisionControllerTest {

    private static final String TOKEN = "s3cret-token";
    private static final String AUTH = "Bearer " + TOKEN;
    private static final UUID SCREENING = UUID.fromString("0f8e2c1a-7d1b-4c3e-9a55-3b9d2a1f6e01");

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AlertDecisions decisions;
    @MockitoBean private AlertDecisionStore store;
    @MockitoBean private SieveProperties properties;

    @BeforeEach
    void setUp() {
        when(properties.audit())
                .thenReturn(new SieveProperties.AuditProperties(TOKEN, 0, "0 30 4 * * *"));
    }

    private static AlertDecision decision(boolean needsReview, DecisionReview review) {
        return new AlertDecision(
                UUID.fromString("5c1d0a3e-2b4f-4e6a-8c7d-9e0f1a2b3c4d"),
                Instant.parse("2026-12-14T12:00:00Z"),
                "CUST-1",
                "OFAC_SDN",
                "36735",
                "PETROV, Ivan",
                "0123456789abcdef",
                "CLEARED",
                "Born 1990, listed 1965",
                "alice",
                SCREENING,
                needsReview,
                UUID.randomUUID(),
                review);
    }

    @Test
    void shouldStoreADecisionAndShowItsStatus() throws Exception {
        when(decisions.decide(
                        eq(SCREENING),
                        eq("OFAC_SDN"),
                        eq("36735"),
                        eq("CLEARED"),
                        eq("Born 1990, listed 1965"),
                        eq("alice")))
                .thenReturn(decision(true, null));

        mockMvc.perform(
                        post("/api/v1/decisions")
                                .header("Authorization", AUTH)
                                .header(ScreeningController.ACTOR_HEADER, "alice")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"auditId\":\""
                                                + SCREENING
                                                + "\",\"list\":\"OFAC_SDN\",\"entityId\":\"36735\","
                                                + "\"decision\":\"CLEARED\","
                                                + "\"note\":\"Born 1990, listed 1965\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reference").value("CUST-1"))
                .andExpect(jsonPath("$.inForce").doesNotExist())
                .andExpect(jsonPath("$.review").doesNotExist());
    }

    @Test
    void shouldRequireANoteAndTheToken() throws Exception {
        String body =
                "{\"auditId\":\""
                        + SCREENING
                        + "\",\"list\":\"OFAC_SDN\",\"entityId\":\"1\","
                        + "\"decision\":\"CLEARED\",\"note\":\"\"}";
        mockMvc.perform(
                        post("/api/v1/decisions")
                                .header("Authorization", AUTH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isBadRequest());
        mockMvc.perform(
                        post("/api/v1/decisions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized());
        verify(decisions, never()).decide(any(), any(), any(), any(), any(), any());
    }

    @Test
    void shouldReturnTheReviewAndRefuseASecondOne() throws Exception {
        AlertDecision approved =
                decision(
                        true,
                        new DecisionReview(
                                UUID.randomUUID(),
                                Instant.parse("2026-12-14T12:05:00Z"),
                                "bob",
                                true,
                                "Agreed",
                                UUID.randomUUID()));
        when(decisions.review(approved.id(), true, "Agreed", "bob")).thenReturn(approved);
        when(decisions.review(approved.id(), true, null, "carol"))
                .thenThrow(
                        new ResponseStatusException(
                                HttpStatus.CONFLICT, "This decision was already reviewed"));

        mockMvc.perform(
                        post("/api/v1/decisions/" + approved.id() + "/review")
                                .header("Authorization", AUTH)
                                .header(ScreeningController.ACTOR_HEADER, "bob")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"approved\":true,\"note\":\"Agreed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_FORCE"))
                .andExpect(jsonPath("$.review.reviewer").value("bob"));
        mockMvc.perform(
                        post("/api/v1/decisions/" + approved.id() + "/review")
                                .header("Authorization", AUTH)
                                .header(ScreeningController.ACTOR_HEADER, "carol")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"approved\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    void shouldListPendingDecisions() throws Exception {
        when(store.list(null, true, null, 100)).thenReturn(List.of(decision(true, null)));
        mockMvc.perform(get("/api/v1/decisions?pending=true").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decisions[0].entityId").value("36735"))
                .andExpect(jsonPath("$.next").doesNotExist());
    }
}
