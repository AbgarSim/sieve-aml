package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.server.config.SieveProperties;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RiskController.class)
class RiskControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private MatchEngine matchEngine;
    @MockitoBean private EntityIndex entityIndex;
    @MockitoBean private SieveProperties properties;

    private void defaults() {
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.80, 50, null, Map.of()));
        when(matchEngine.screen(any(), any())).thenReturn(List.of());
    }

    @Test
    void shouldScoreEachSubjectWhenTransactionsAreGiven() throws Exception {
        defaults();
        String body =
                """
                {"transactions":[
                  {"id":"t1","subjectId":"cust-1","counterparty":"Acme Ltd","amount":9500,
                   "currency":"USD","timestamp":"2026-12-01T10:00:00Z","direction":"OUT"},
                  {"id":"t2","subjectId":"cust-1","counterparty":"Acme Ltd","amount":9600,
                   "currency":"USD","timestamp":"2026-12-01T11:00:00Z","direction":"OUT"}]}
                """;

        mockMvc.perform(
                        post("/api/v1/risk/assess")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjects").value(1))
                .andExpect(jsonPath("$.assessments[0].subjectId").value("cust-1"))
                .andExpect(jsonPath("$.assessments[0].transactionCount").value(2));
    }

    @Test
    void shouldRejectRequestWithoutTransactions() throws Exception {
        defaults();
        mockMvc.perform(
                        post("/api/v1/risk/assess")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("transactions is required"));
    }
}
