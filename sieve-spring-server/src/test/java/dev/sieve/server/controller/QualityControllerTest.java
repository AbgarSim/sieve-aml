package dev.sieve.server.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.core.model.ListSource;
import dev.sieve.ingest.dataset.QualityReport;
import dev.sieve.server.quality.QualityStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(QualityController.class)
class QualityControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private QualityStore store;

    private static QualityReport report(ListSource source, boolean passed) {
        return new QualityReport(
                source,
                7,
                Instant.parse("2026-12-14T03:00:00Z"),
                120,
                passed,
                List.of(
                        new QualityReport.Check(
                                "unresolved-country",
                                "Country that resolves to no country",
                                passed ? 0 : 12,
                                100,
                                passed ? 0.0 : 0.12,
                                0.05,
                                passed,
                                passed ? List.of() : List.of("Atlantis"))),
                Map.of("country", 0.83));
    }

    @Test
    void shouldSummariseTheLatestReports() throws Exception {
        when(store.latest())
                .thenReturn(
                        List.of(
                                report(ListSource.OFAC_SDN, true),
                                report(ListSource.UN_CONSOLIDATED, false)));

        mockMvc.perform(get("/api/v1/quality"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed").value(false))
                .andExpect(jsonPath("$.failing[0]").value("UN_CONSOLIDATED"))
                .andExpect(jsonPath("$.lists[1].checks[0].examples[0]").value("Atlantis"))
                .andExpect(jsonPath("$.lists[1].completeness.country").value(0.83))
                .andExpect(jsonPath("$.lists[0].failed").doesNotExist());
    }

    @Test
    void shouldListTheReportsOfOneVersion() throws Exception {
        when(store.forVersion(7)).thenReturn(List.of(report(ListSource.OFAC_SDN, true)));
        mockMvc.perform(get("/api/v1/datasets/7/quality"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("OFAC_SDN"))
                .andExpect(jsonPath("$[0].version").value(7));
    }
}
