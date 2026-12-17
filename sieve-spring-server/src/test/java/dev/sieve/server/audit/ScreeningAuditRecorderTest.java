package dev.sieve.server.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.IndexStats;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.audit.AuditRecord;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.audit.AuditRecorder.Screening;
import dev.sieve.store.audit.AuditTrail;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class ScreeningAuditRecorderTest {

    private AuditTrail trail;
    private EntityIndex index;
    private ScreeningAuditRecorder recorder;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        trail = mock(AuditTrail.class);
        index = mock(EntityIndex.class);
        when(index.stats())
                .thenReturn(
                        new IndexStats(
                                3,
                                Map.of(ListSource.OFAC_SDN, 2, ListSource.UN_CONSOLIDATED, 1),
                                Map.of(EntityType.INDIVIDUAL, 3),
                                Instant.parse("2026-12-13T03:00:00Z")));
        when(trail.append(any()))
                .thenAnswer(
                        inv -> {
                            List<AuditEntry> entries = inv.getArgument(0);
                            long[] seq = {0};
                            return entries.stream()
                                    .map(e -> AuditRecord.seal(++seq[0], e, "0".repeat(64)))
                                    .toList();
                        });
        ObjectProvider<org.springframework.boot.info.BuildProperties> build =
                mock(ObjectProvider.class);
        recorder =
                new ScreeningAuditRecorder(
                        trail, index, mock(MatchEngine.class), new ObjectMapper(), build);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldStoreRequestResultsAndVersions() {
        MatchResult hit = new MatchResult(entity(), 0.93, "primaryName", "JARO_WINKLER");

        UUID id =
                recorder.record(
                                "NAME",
                                new Caller("  analyst-7 ", ""),
                                new Screening(
                                        "John Doe",
                                        Map.of("name", "John Doe"),
                                        0.8,
                                        List.of(hit),
                                        5))
                        .orElseThrow();

        ArgumentCaptor<List<AuditEntry>> captor = ArgumentCaptor.forClass(List.class);
        verify(trail).append(captor.capture());
        AuditEntry e = captor.getValue().get(0);
        assertThat(e.id()).isEqualTo(id);
        assertThat(e.actor()).isEqualTo("analyst-7");
        assertThat(e.reference()).isNull();
        assertThat(e.outcome()).isEqualTo("MATCH");
        assertThat(e.topScore()).isEqualTo(0.93);
        assertThat(e.request()).isEqualTo("{\"name\":\"John Doe\"}");
        assertThat(e.result())
                .contains("\"entityId\":\"OFAC-1\"")
                .contains("\"list\":\"OFAC_SDN\"");
        assertThat(e.dataset())
                .isEqualTo(
                        "{\"lastUpdated\":\"2026-12-13T03:00:00Z\",\"entities\":3,"
                                + "\"lists\":{\"OFAC_SDN\":2,\"UN_CONSOLIDATED\":1}}");
        assertThat(e.datasetVersion()).isEqualTo(AuditRecord.sha256(e.dataset()).substring(0, 16));
        assertThat(e.algorithmVersion()).startsWith("sieve dev ");
    }

    @Test
    void shouldReturnNothingAndNotThrowWhenTheTrailFails() {
        doThrow(new IllegalStateException("database down")).when(trail).append(any());

        assertThat(
                        recorder.record(
                                "NAME",
                                Caller.ANONYMOUS,
                                new Screening("X", Map.of(), 0.8, List.of(), 1)))
                .isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldStoreOtherScreeningsWithTheirOwnOutcomeAndResult() {
        UUID id =
                recorder.recordResult(
                                "WALLET",
                                new Caller("bot", "CUST-1"),
                                "0xabc",
                                Map.of("address", "0xabc"),
                                1.0,
                                "MATCH",
                                1,
                                1.0,
                                Map.of("matches", List.of("OFAC_SDN/1")),
                                2)
                        .orElseThrow();

        ArgumentCaptor<List<AuditEntry>> captor = ArgumentCaptor.forClass(List.class);
        verify(trail).append(captor.capture());
        AuditEntry e = captor.getValue().get(0);
        assertThat(e.id()).isEqualTo(id);
        assertThat(e.kind()).isEqualTo("WALLET");
        assertThat(e.batchId()).isNull();
        assertThat(e.reference()).isEqualTo("CUST-1");
        assertThat(e.outcome()).isEqualTo("MATCH");
        assertThat(e.result()).isEqualTo("{\"matches\":[\"OFAC_SDN/1\"]}");
        assertThat(e.datasetVersion()).hasSize(16);
    }

    @Test
    void shouldReturnNothingWhenOtherScreeningCannotBeStored() {
        doThrow(new IllegalStateException("database down")).when(trail).append(any());

        assertThat(
                        recorder.recordResult(
                                "ADDRESS",
                                Caller.ANONYMOUS,
                                "x",
                                Map.of(),
                                0.8,
                                "NO_MATCH",
                                0,
                                null,
                                List.of(),
                                1))
                .isEmpty();
    }

    private static SanctionedEntity entity() {
        NameInfo name =
                new NameInfo(
                        "DOE, John",
                        "John",
                        "DOE",
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        return new SanctionedEntity(
                "OFAC-1",
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                name,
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
