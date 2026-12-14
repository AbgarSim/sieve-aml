package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.server.audit.AuditEntry;
import dev.sieve.server.audit.AuditRecord;
import dev.sieve.server.audit.AuditTrail;
import dev.sieve.server.audit.ChainVerification;
import dev.sieve.server.audit.ScreeningReplayer;
import dev.sieve.server.config.SieveProperties;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(AuditController.class)
class AuditControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuditTrail trail;
    @MockitoBean private SieveProperties properties;
    @MockitoBean private ScreeningReplayer replayer;

    @BeforeEach
    void setUp() {
        when(properties.audit())
                .thenReturn(new SieveProperties.AuditProperties(TOKEN, 0, "0 30 4 * * *"));
    }

    private static final String TOKEN = "s3cret-token";

    private static MockHttpServletRequestBuilder authed(String path) {
        return get(path).header("Authorization", "Bearer " + TOKEN);
    }

    private static AuditRecord record(long seq, String query) {
        AuditEntry entry =
                new AuditEntry(
                        UUID.randomUUID(),
                        Instant.parse("2026-12-13T08:00:00Z"),
                        "NAME",
                        null,
                        "analyst",
                        "CUST-1",
                        query,
                        "MATCH",
                        1,
                        0.93,
                        0.8,
                        "sieve dev CompositeMatchEngine",
                        "abcdef0123456789",
                        4,
                        "{\"name\":\"" + query + "\"}",
                        "[{\"entityId\":\"OFAC-1\",\"score\":0.93}]",
                        "{\"entities\":10,\"lists\":{\"OFAC_SDN\":10}}");
        return AuditRecord.seal(seq, entry, AuditRecord.GENESIS_HASH);
    }

    @Test
    void shouldReturnStoredJsonAsObjectsWhenGettingARecord() throws Exception {
        AuditRecord rec = record(1, "John Doe");
        when(trail.find(rec.entry().id())).thenReturn(Optional.of(rec));

        mockMvc.perform(authed("/api/v1/audit/" + rec.entry().id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seq").value(1))
                .andExpect(jsonPath("$.query").value("John Doe"))
                .andExpect(jsonPath("$.request.name").value("John Doe"))
                .andExpect(jsonPath("$.result[0].entityId").value("OFAC-1"))
                .andExpect(jsonPath("$.dataset.lists.OFAC_SDN").value(10))
                .andExpect(jsonPath("$.hash").value(rec.hash()));
    }

    @Test
    void shouldReturnNotFoundWhenIdIsUnknown() throws Exception {
        when(trail.find(any())).thenReturn(Optional.empty());

        mockMvc.perform(authed("/api/v1/audit/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldPassFiltersAndOfferNextPageWhenPageIsFull() throws Exception {
        when(trail.list(
                        argThat(
                                f ->
                                        "MATCH".equals(f.outcome())
                                                && "doe".equals(f.query())
                                                && Instant.parse("2026-12-01T00:00:00Z")
                                                        .equals(f.from())),
                        eq(10L),
                        eq(2)))
                .thenReturn(List.of(record(9, "John Doe"), record(8, "Jane Doe")));

        mockMvc.perform(
                        authed("/api/v1/audit")
                                .param("q", "doe")
                                .param("outcome", "match")
                                .param("from", "2026-12-01T00:00:00Z")
                                .param("before", "10")
                                .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records.length()").value(2))
                .andExpect(jsonPath("$.nextBefore").value(8));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldExportOneJsonLinePerRecord() throws Exception {
        doAnswer(
                        inv -> {
                            Consumer<AuditRecord> consumer = inv.getArgument(1);
                            consumer.accept(record(1, "A"));
                            consumer.accept(record(2, "B"));
                            return null;
                        })
                .when(trail)
                .export(any(), any(Consumer.class));

        MvcResult started =
                mockMvc.perform(authed("/api/v1/audit/export"))
                        .andExpect(request().asyncStarted())
                        .andReturn();
        String body =
                mockMvc.perform(asyncDispatch(started))
                        .andExpect(status().isOk())
                        .andExpect(content().contentType("application/x-ndjson"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        org.assertj.core.api.Assertions.assertThat(body.lines().toList())
                .hasSize(2)
                .allMatch(line -> line.startsWith("{\"seq\":") && line.contains("\"hash\""));
    }

    @Test
    void shouldRefuseReadsWithoutTheToken() throws Exception {
        mockMvc.perform(get("/api/v1/audit"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mockMvc.perform(get("/api/v1/audit/verify").header("Authorization", "Bearer wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRefuseEveryReadWhenNoTokenIsConfigured() throws Exception {
        when(properties.audit()).thenReturn(new SieveProperties.AuditProperties("", 0, ""));

        mockMvc.perform(get("/api/v1/audit/export").header("Authorization", "Bearer "))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void shouldReplayAStoredScreening() throws Exception {
        AuditRecord rec = record(1, "John Doe");
        when(trail.find(rec.entry().id())).thenReturn(Optional.of(rec));
        when(replayer.replay(rec))
                .thenReturn(
                        new ScreeningReplayer.Replay(
                                rec.entry().id().toString(),
                                "NAME",
                                "John Doe",
                                "v3:abcdef0123456789",
                                true,
                                null,
                                true,
                                10,
                                "a",
                                "a",
                                true,
                                List.of(),
                                List.of()));

        mockMvc.perform(
                        post("/api/v1/audit/" + rec.entry().id() + "/replay")
                                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.datasetReproduced").value(true))
                .andExpect(jsonPath("$.sameResults").value(true));
        mockMvc.perform(post("/api/v1/audit/" + rec.entry().id() + "/replay"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReportChainState() throws Exception {
        when(trail.verify()).thenReturn(new ChainVerification(true, 3, "a".repeat(64), null, null));

        mockMvc.perform(authed("/api/v1/audit/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intact").value(true))
                .andExpect(jsonPath("$.records").value(3));
    }
}
