package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.monitoring.MonitoredCustomer;
import dev.sieve.server.monitoring.MonitoringEvent;
import dev.sieve.server.monitoring.MonitoringHit;
import dev.sieve.server.monitoring.MonitoringStore;
import dev.sieve.server.monitoring.PortfolioMonitor;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MonitoringController.class)
class MonitoringControllerTest {

    private static final String TOKEN = "s3cret-token";
    private static final String AUTH = "Bearer " + TOKEN;

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PortfolioMonitor monitor;
    @MockitoBean private MonitoringStore store;
    @MockitoBean private SieveProperties properties;

    @BeforeEach
    void setUp() {
        when(properties.audit())
                .thenReturn(new SieveProperties.AuditProperties(TOKEN, 0, "0 30 4 * * *"));
        when(properties.monitoring())
                .thenReturn(new SieveProperties.MonitoringProperties(true, ""));
    }

    private static MonitoredCustomer customer() {
        Instant at = Instant.parse("2026-12-14T10:00:00Z");
        return new MonitoredCustomer(
                "CUST-1",
                new ScreeningRequestDto("Ivan Petrov", null, null, null),
                at,
                "analyst",
                at,
                "v3:00ff",
                UUID.randomUUID());
    }

    @Test
    void shouldAddACustomerAndReturnItsHits() throws Exception {
        Instant at = Instant.parse("2026-12-14T10:00:00Z");
        MonitoringHit hit =
                new MonitoringHit(
                        "OFAC_SDN",
                        "36735",
                        "PETROV, Ivan",
                        0.97,
                        "0123456789abcdef",
                        at,
                        "v3:00ff");
        MonitoringEvent added =
                new MonitoringEvent(
                        1,
                        at,
                        null,
                        "ADDED",
                        "CUST-1",
                        "NEW",
                        "OFAC_SDN",
                        "36735",
                        "PETROV, Ivan",
                        0.97,
                        null,
                        "v3:00ff",
                        UUID.randomUUID(),
                        false);
        when(monitor.add(eq("CUST-1"), any(), eq("analyst")))
                .thenReturn(
                        new PortfolioMonitor.Added(
                                "ADDED", customer(), List.of(hit), List.of(added)));

        mockMvc.perform(
                        put("/api/v1/monitoring/customers/CUST-1")
                                .header("Authorization", AUTH)
                                .header(ScreeningController.ACTOR_HEADER, "analyst")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Ivan Petrov\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customer.reference").value("CUST-1"))
                .andExpect(jsonPath("$.customer.request.name").value("Ivan Petrov"))
                .andExpect(jsonPath("$.hits[0].entityId").value("36735"))
                .andExpect(jsonPath("$.changes[0].change").value("NEW"))
                .andExpect(jsonPath("$.changes[0].previousScore").doesNotExist());
    }

    @Test
    void shouldRefuseWithoutTheToken() throws Exception {
        mockMvc.perform(
                        put("/api/v1/monitoring/customers/CUST-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Ivan Petrov\"}"))
                .andExpect(status().isUnauthorized());
        verify(monitor, never()).add(any(), any(), any());
    }

    @Test
    void shouldRejectARequestWithoutAName() throws Exception {
        mockMvc.perform(
                        put("/api/v1/monitoring/customers/CUST-1")
                                .header("Authorization", AUTH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnNotFoundForAnUnknownCustomer() throws Exception {
        when(store.find("NOPE")).thenReturn(java.util.Optional.empty());
        when(store.delete("NOPE")).thenReturn(false);
        mockMvc.perform(get("/api/v1/monitoring/customers/NOPE").header("Authorization", AUTH))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/monitoring/customers/NOPE").header("Authorization", AUTH))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldPageEventsAfterTheLastSeenPosition() throws Exception {
        Instant at = Instant.parse("2026-12-14T10:00:00Z");
        MonitoringEvent e =
                new MonitoringEvent(
                        8,
                        at,
                        UUID.randomUUID(),
                        "DATASET",
                        "CUST-1",
                        "REMOVED",
                        "OFAC_SDN",
                        "36735",
                        "PETROV, Ivan",
                        null,
                        0.97,
                        "v4:0aa0",
                        UUID.randomUUID(),
                        false);
        when(store.events(null, 7L, 1)).thenReturn(List.of(e));

        mockMvc.perform(
                        get("/api/v1/monitoring/events?after=7&limit=1")
                                .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].change").value("REMOVED"))
                .andExpect(jsonPath("$.events[0].score").doesNotExist())
                .andExpect(jsonPath("$.next").value(8));
    }
}
