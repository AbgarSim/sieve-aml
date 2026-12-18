package dev.sieve.store.subjectaccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.audit.AuditRecord;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.monitoring.MonitoredCustomer;
import dev.sieve.store.monitoring.MonitoringEvent;
import dev.sieve.store.monitoring.MonitoringHit;
import dev.sieve.store.monitoring.MonitoringStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SubjectAccessTest {

    private static final String REF = "CUST-1042";
    private static final Instant T0 = Instant.parse("2026-11-02T09:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AuditTrail trail;
    private AlertDecisionStore decisions;
    private MonitoringStore monitoring;
    private AuditRecorder recorder;
    private SubjectAccess subjectAccess;

    private final UUID screeningId = UUID.randomUUID();
    private final UUID onboardingId = UUID.randomUUID();
    private final UUID decisionAuditId = UUID.randomUUID();
    private final UUID decisionId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        trail = mock(AuditTrail.class);
        decisions = mock(AlertDecisionStore.class);
        monitoring = mock(MonitoringStore.class);
        recorder = mock(AuditRecorder.class);
        subjectAccess =
                new SubjectAccess(
                        trail,
                        decisions,
                        monitoring,
                        recorder,
                        objectMapper,
                        0,
                        Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC));
        when(trail.list(any(), isNull(), anyInt()))
                .thenReturn(
                        List.of(
                                record(
                                        decisionAuditId,
                                        "DECISION",
                                        T0.plusSeconds(300),
                                        "{}",
                                        "{}"),
                                record(
                                        onboardingId,
                                        "ONBOARDING",
                                        T0.plusSeconds(60),
                                        "{\"customer\":{\"name\":\"Jane Example\","
                                                + "\"dateOfBirth\":\"1980-04-01\",\"country\":\"GB\"}}",
                                        "{\"verdict\":\"REVIEW\",\"parties\":[{\"hits\":[{\"list\":"
                                                + "\"OFAC_SDN\",\"entityId\":\"36735\",\"name\":"
                                                + "\"Jane Exampel\",\"score\":0.91}]}]}"),
                                record(
                                        screeningId,
                                        "NAME",
                                        T0,
                                        "{\"name\":\"Jane Example\"}",
                                        "[]")));
        when(decisions.list(eq(REF), eq(false), isNull(), anyInt()))
                .thenReturn(
                        List.of(
                                new AlertDecision(
                                        decisionId,
                                        T0.plusSeconds(300),
                                        REF,
                                        "OFAC_SDN",
                                        "36735",
                                        "Jane Exampel",
                                        "digest",
                                        "CLEARED",
                                        "Born 1980, listed person born 1955",
                                        "analyst-7",
                                        onboardingId,
                                        false,
                                        decisionAuditId,
                                        null)));
        when(monitoring.find(REF))
                .thenReturn(
                        Optional.of(
                                new MonitoredCustomer(
                                        REF,
                                        Map.of("name", "Jane Example"),
                                        T0.plusSeconds(400),
                                        "analyst-7",
                                        T0.plusSeconds(500),
                                        "v3:abc",
                                        UUID.randomUUID())));
        when(monitoring.hits(REF))
                .thenReturn(
                        List.of(
                                new MonitoringHit(
                                        "OFAC_SDN",
                                        "36735",
                                        "Jane Exampel",
                                        0.91,
                                        "digest",
                                        T0,
                                        "v3:abc")));
        when(monitoring.events(eq(REF), isNull(), anyInt()))
                .thenReturn(
                        List.of(
                                new MonitoringEvent(
                                        11,
                                        T0.plusSeconds(600),
                                        UUID.randomUUID(),
                                        "DATASET",
                                        REF,
                                        "NEW",
                                        "UN_CONSOLIDATED",
                                        "QDi.1",
                                        "J. Example",
                                        0.86,
                                        null,
                                        "v4:def",
                                        UUID.randomUUID(),
                                        false)));
        when(recorder.recordResult(
                        anyString(),
                        any(),
                        anyString(),
                        any(),
                        anyDouble(),
                        anyString(),
                        anyInt(),
                        any(),
                        any(),
                        anyLong()))
                .thenReturn(Optional.of(UUID.randomUUID()));
    }

    @Test
    void shouldListEveryStoredItemOldestFirstWhenFoundByReference() {
        SubjectAccessItems found = subjectAccess.find(request(List.of(), List.of()));

        assertThat(found.items())
                .extracting(SubjectAccessItem::id)
                .containsExactly(
                        "screening:" + screeningId,
                        "screening:" + onboardingId,
                        "decision:" + decisionId,
                        "monitoring:" + REF,
                        "monitoring-change:11");
        assertThat(found.dueBy()).isEqualTo("2027-01-10");
        assertThat(found.truncated()).isFalse();
    }

    @Test
    void shouldSkipDecisionAndSubjectAccessAuditRecordsWhenListingScreenings() {
        SubjectAccessItems found = subjectAccess.find(request(List.of(), List.of()));

        assertThat(found.items())
                .extracting(SubjectAccessItem::id)
                .doesNotContain("screening:" + decisionAuditId);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPullListHitsOutOfNestedResultsWhenDescribingAScreening() {
        SubjectAccessItem onboarding =
                subjectAccess.find(request(List.of(), List.of())).items().get(1);

        assertThat((List<Object>) onboarding.data().get("matches"))
                .containsExactly(
                        Map.of(
                                "list",
                                "OFAC_SDN",
                                "entityId",
                                "36735",
                                "name",
                                "Jane Exampel",
                                "score",
                                0.91));
        assertThat(onboarding.data()).doesNotContainKey("actor");
    }

    @Test
    void shouldLeaveNoTraceOfWithheldItemsWhenMakingTheReport() throws Exception {
        String withheld = "decision:" + decisionId;

        SubjectAccessResult result =
                subjectAccess.report(request(List.of(withheld), List.of()), "dpo-1");

        String json = objectMapper.writeValueAsString(result.report());
        assertThat(json)
                .doesNotContain(decisionId.toString())
                .doesNotContain("Born 1980")
                .doesNotContain("analyst-7")
                .doesNotContain("withh");
        assertThat(result.report().data())
                .extracting(SubjectAccessItem::id)
                .doesNotContain(withheld)
                .hasSize(4);
        assertThat(result.internal().withheld()).containsExactly(withheld);
        assertThat(result.internal().contentHash())
                .isEqualTo(AuditRecord.sha256(objectMapper.writeValueAsString(result.report())));
        verify(recorder)
                .recordResult(
                        eq(SubjectAccess.KIND),
                        eq(new AuditRecorder.Caller("dpo-1", REF)),
                        eq("Jane Example"),
                        any(),
                        eq(1.0),
                        eq("ANSWERED"),
                        eq(4),
                        isNull(),
                        any(),
                        eq(0L));
    }

    @Test
    void shouldReportItemsWithACheckHintWhenTheyAreDisclosed() {
        SubjectAccessResult result = subjectAccess.report(request(List.of(), List.of()), null);

        assertThat(result.internal().unchecked()).containsExactly("decision:" + decisionId);
        assertThat(result.report().data()).allSatisfy(i -> assertThat(i.check()).isNull());
    }

    @Test
    void shouldFillTheArticle15SectionsWhenDataIsHeld() {
        SubjectAccessReport report =
                subjectAccess.report(request(List.of(), List.of()), null).report();

        assertThat(report.status()).isEqualTo("DRAFT");
        assertThat(report.sections())
                .extracting(SubjectAccessReport.Section::article)
                .contains(
                        "Art. 15(1)(a)",
                        "Art. 15(1)(b)",
                        "Art. 15(1)(c)",
                        "Art. 15(1)(d)",
                        "Art. 15(1)(e)",
                        "Art. 15(1)(f)",
                        "Art. 15(1)(g)",
                        "Art. 15(1)(h)");
        assertThat(section(report, "Art. 15(1)(b)"))
                .startsWith("Your name")
                .contains("your date of birth")
                .contains("your nationality or country")
                .contains("decisions on the alerts");
        assertThat(section(report, "Art. 15(1)(g)")).contains("OFAC_SDN, UN_CONSOLIDATED");
        assertThat(section(report, "Art. 15(1)(d)")).contains("five years");
    }

    @Test
    void shouldSayNothingIsHeldWhenNoRecordIsFound() {
        when(trail.list(any(), isNull(), anyInt())).thenReturn(List.of());
        when(decisions.list(any(), eq(false), isNull(), anyInt())).thenReturn(List.of());
        when(monitoring.find(REF)).thenReturn(Optional.empty());
        when(monitoring.events(eq(REF), isNull(), anyInt())).thenReturn(List.of());

        SubjectAccessReport report =
                subjectAccess.report(request(List.of(), List.of()), null).report();

        assertThat(report.data()).isEmpty();
        assertThat(report.sections().get(0).text()).contains("found no personal data");
    }

    @Test
    void shouldMarkItemsFoundByNameForCheckingWhenSearchingByName() {
        SubjectAccessRequest byName =
                new SubjectAccessRequest(
                        "Jane Example",
                        "2026-12-18",
                        List.of(),
                        List.of("Jane Example"),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);

        SubjectAccessItems found = subjectAccess.find(byName);

        assertThat(found.items()).isNotEmpty().allSatisfy(i -> assertThat(i.check()).isNotNull());
        verify(decisions, never()).list(any(), eq(false), any(), anyInt());
    }

    @Test
    void shouldRefuseWhenAWithheldIdIsUnknown() {
        assertThatThrownBy(
                        () ->
                                subjectAccess.report(
                                        request(List.of("decision:nope"), List.of()), null))
                .isInstanceOf(StoreRequestException.class)
                .hasMessageContaining("decision:nope");
        verify(recorder, never())
                .recordResult(
                        anyString(),
                        any(),
                        anyString(),
                        any(),
                        anyDouble(),
                        anyString(),
                        anyInt(),
                        any(),
                        any(),
                        anyLong());
    }

    @Test
    void shouldRefuseWhenNeitherReferenceNorNameIsGiven() {
        SubjectAccessRequest empty =
                new SubjectAccessRequest(
                        "Jane Example",
                        "2026-12-18",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);

        assertThatThrownBy(() -> subjectAccess.find(empty))
                .isInstanceOf(StoreRequestException.class)
                .hasMessageContaining("reference or name");
    }

    @Test
    void shouldRefuseWhenTheReceivedDateIsNotADate() {
        SubjectAccessRequest bad =
                new SubjectAccessRequest(
                        "Jane Example",
                        "18/12/2026",
                        List.of(REF),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);

        assertThatThrownBy(() -> subjectAccess.find(bad))
                .isInstanceOf(StoreRequestException.class)
                .hasMessageContaining("YYYY-MM-DD");
    }

    @Test
    void shouldWriteADraftLetterWithEverySectionWhenRenderingMarkdown() {
        SubjectAccessReport report =
                subjectAccess.report(request(List.of(), List.of()), null).report();

        String md = SubjectAccessLetter.markdown(report, objectMapper);

        assertThat(md)
                .startsWith("> DRAFT")
                .contains("To: Jane Example")
                .contains("Answer due by: 2027-01-10")
                .contains("## Automated processing")
                .contains("## The records")
                .contains("Alert cleared against Jane Exampel (OFAC_SDN)");
    }

    private SubjectAccessRequest request(List<String> withhold, List<String> exclude) {
        return new SubjectAccessRequest(
                "Jane Example",
                "2026-12-10",
                List.of(REF),
                null,
                new ArrayList<>(withhold),
                new ArrayList<>(exclude),
                "Example Bank Ltd",
                "dpo@example.com",
                null,
                null,
                null,
                null);
    }

    private static String section(SubjectAccessReport report, String article) {
        return report.sections().stream()
                .filter(s -> s.article().equals(article))
                .findFirst()
                .orElseThrow()
                .text();
    }

    private static AuditRecord record(
            UUID id, String kind, Instant at, String request, String result) {
        return new AuditRecord(
                1,
                new AuditEntry(
                        id,
                        at,
                        kind,
                        null,
                        "analyst-7",
                        REF,
                        "Jane Example",
                        "MATCH",
                        1,
                        0.91,
                        0.8,
                        "sieve 0.1.0 JaroWinklerEngine",
                        "v3:abc",
                        12,
                        request,
                        result,
                        "{}"),
                AuditRecord.GENESIS_HASH,
                AuditRecord.GENESIS_HASH);
    }
}
