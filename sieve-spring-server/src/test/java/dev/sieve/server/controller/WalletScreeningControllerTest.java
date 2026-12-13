package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.mapper.ScreeningMapper;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(WalletScreeningController.class)
@Import({ScreeningMapper.class, WalletScreeningControllerTest.Beans.class})
class WalletScreeningControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private ScreeningAuditRecorder auditRecorder;

    @TestConfiguration
    static class Beans {
        @Bean
        EntityIndex entityIndex() {
            return new InMemoryEntityIndex();
        }
    }

    @Test
    void shouldStoreAWalletScreeningInTheAuditTrail() throws Exception {
        UUID auditId = UUID.randomUUID();
        when(auditRecorder.recordResult(
                        eq("WALLET"),
                        any(),
                        any(),
                        any(),
                        eq(1.0),
                        any(),
                        eq(0),
                        any(),
                        any(),
                        anyLong()))
                .thenReturn(Optional.of(auditId));

        mockMvc.perform(
                        post("/api/v1/screen/wallet")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("X-Sieve-Actor", "payments")
                                .content(
                                        "{\"address\": \"0x0000000000000000000000000000000000000001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listed").value(false))
                .andExpect(jsonPath("$.auditId").value(auditId.toString()));

        verify(auditRecorder)
                .recordResult(
                        eq("WALLET"),
                        argThat(c -> "payments".equals(c.actor())),
                        eq("0x0000000000000000000000000000000000000001"),
                        any(),
                        eq(1.0),
                        eq("NO_MATCH"),
                        eq(0),
                        eq(null),
                        any(),
                        anyLong());
    }
}
