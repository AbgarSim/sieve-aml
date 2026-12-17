package dev.sieve.server.decision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.EvidenceWeights;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.server.monitoring.MonitoringEvent;
import dev.sieve.server.monitoring.MonitoringStore;
import dev.sieve.server.monitoring.PortfolioMonitor;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.audit.AuditRecorder.Screening;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisionStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Takes, reviews and applies decisions on hits on a real PostgreSQL database. Set {@code
 * SIEVE_TEST_DB_URL} to run it; CI provides one.
 */
class AlertDecisionsIT {

    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private ObjectMapper json;
    private AuditTrail trail;
    private AlertDecisionStore store;
    private InMemoryEntityIndex index;
    private CompositeMatchEngine engine;
    private ScreeningAuditRecorder recorder;
    private SieveProperties properties;
    private AlertDecisions decisions;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        String url = System.getenv("SIEVE_TEST_DB_URL");
        assumeTrue(url != null && !url.isBlank(), "SIEVE_TEST_DB_URL is not set");
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(
                        url,
                        System.getenv().getOrDefault("SIEVE_TEST_DB_USER", "sieve"),
                        System.getenv().getOrDefault("SIEVE_TEST_DB_PASSWORD", "sieve"));
        Flyway.configure().dataSource(dataSource).cleanDisabled(false).load().clean();
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        json = new ObjectMapper().findAndRegisterModules();
        trail = new AuditTrail(jdbc, transactions);
        store = new AlertDecisionStore(jdbc);
        index = new InMemoryEntityIndex();
        index.add(person("1", "Ivan Petrov", null));
        engine = SieveConfiguration.compositeEngine(EvidenceWeights.standard());
        recorder =
                new ScreeningAuditRecorder(trail, index, engine, json, mock(ObjectProvider.class));
        properties = mock(SieveProperties.class);
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.8, 50, null, null));
        when(properties.monitoring())
                .thenReturn(new SieveProperties.MonitoringProperties(true, ""));
        secondReview("none");
        decisions = new AlertDecisions(store, trail, recorder, index, properties, json);
    }

    private void secondReview(String mode) {
        when(properties.decisions()).thenReturn(new SieveProperties.DecisionProperties(mode));
        decisions = new AlertDecisions(store, trail, recorder, index, properties, json);
    }

    private static SanctionedEntity person(String id, String name, String remarks) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                remarks,
                null,
                null,
                Instant.EPOCH);
    }

    private record Screened(UUID auditId, List<MatchResult> results) {}

    private Screened screen(String name, String reference) {
        ScreeningRequestDto dto = new ScreeningRequestDto(name, null, null, null);
        List<MatchResult> results = engine.screen(new ScreeningMapper().toDomain(dto, 0.8), index);
        UUID id =
                recorder.record(
                                "NAME",
                                new Caller("alice", reference),
                                new Screening(name, dto, 0.8, results, 1))
                        .orElseThrow();
        return new Screened(id, results);
    }

    private ScreeningResponseDto marked(String reference) {
        Screened s = screen("Ivan Petrov", reference);
        ScreeningResponseDto response =
                new ScreeningMapper().toScreeningResponse("Ivan Petrov", s.results(), 50);
        return decisions.mark(reference, s.results(), response);
    }

    private static HttpStatus statusOf(Runnable call) {
        try {
            call.run();
        } catch (StoreRequestException e) {
            return HttpStatus.valueOf(e.status());
        }
        return HttpStatus.OK;
    }

    @Test
    void shouldClearAHitForTheCustomerUntilTheListChangesTheRecord() {
        assertThat(marked("C-1").openMatches()).isEqualTo(1);

        Screened s = screen("Ivan Petrov", "C-1");
        AlertDecision d =
                decisions.decide(
                        s.auditId(), "OFAC_SDN", "1", "cleared", "Born 1990, listed 1965", "alice");
        assertThat(d.status()).isEqualTo("IN_FORCE");
        assertThat(trail.find(d.auditId()).orElseThrow().entry().kind()).isEqualTo("DECISION");

        ScreeningResponseDto cleared = marked("C-1");
        assertThat(cleared.openMatches()).isZero();
        assertThat(cleared.results().get(0).decision().decision()).isEqualTo("CLEARED");
        assertThat(cleared.results().get(0).decision().recordChanged()).isFalse();
        // Another customer with the same name still alerts.
        assertThat(marked("C-2").openMatches()).isEqualTo(1);
        assertThat(marked("C-2").results().get(0).decision()).isNull();

        // The list changes the record: the clearance lapses.
        index.replaceSource(ListSource.OFAC_SDN, List.of(person("1", "Ivan Petrov", "New remark")));
        ScreeningResponseDto changed = marked("C-1");
        assertThat(changed.openMatches()).isEqualTo(1);
        assertThat(changed.results().get(0).decision().recordChanged()).isTrue();

        // A later confirmation replaces the clearance.
        Screened again = screen("Ivan Petrov", "C-1");
        decisions.decide(again.auditId(), "OFAC_SDN", "1", "CONFIRMED", "Same passport", "bob");
        ScreeningResponseDto confirmed = marked("C-1");
        assertThat(confirmed.openMatches()).isEqualTo(1);
        assertThat(confirmed.results().get(0).decision().decision()).isEqualTo("CONFIRMED");
        assertThat(store.list("C-1", false, null, 10)).hasSize(2);
        assertThat(trail.verify().intact()).isTrue();
    }

    @Test
    void shouldRefuseDecisionsThatCannotApply() {
        Screened anonymous = screen("Ivan Petrov", null);
        Screened s = screen("Ivan Petrov", "C-1");

        assertThat(
                        statusOf(
                                () ->
                                        decisions.decide(
                                                anonymous.auditId(),
                                                "OFAC_SDN",
                                                "1",
                                                "CLEARED",
                                                "x",
                                                "alice")))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(
                        statusOf(
                                () ->
                                        decisions.decide(
                                                s.auditId(),
                                                "OFAC_SDN",
                                                "999",
                                                "CLEARED",
                                                "x",
                                                "alice")))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(
                        statusOf(
                                () ->
                                        decisions.decide(
                                                s.auditId(),
                                                "OFAC_SDN",
                                                "1",
                                                "MAYBE",
                                                "x",
                                                "alice")))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(
                        statusOf(
                                () ->
                                        decisions.decide(
                                                s.auditId(),
                                                "OFAC_SDN",
                                                "1",
                                                "CLEARED",
                                                "x",
                                                null)))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(
                        statusOf(
                                () ->
                                        decisions.decide(
                                                UUID.randomUUID(),
                                                "OFAC_SDN",
                                                "1",
                                                "CLEARED",
                                                "x",
                                                "alice")))
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void shouldApplyAClearanceOnlyOnceASecondReviewerApprovesIt() {
        secondReview("cleared");
        Screened s = screen("Ivan Petrov", "C-1");
        AlertDecision d =
                decisions.decide(
                        s.auditId(), "OFAC_SDN", "1", "CLEARED", "Different person", "alice");
        assertThat(d.status()).isEqualTo("PENDING");
        assertThat(marked("C-1").openMatches()).isEqualTo(1);
        assertThat(store.list(null, true, null, 10))
                .extracting(AlertDecision::id)
                .containsExactly(d.id());

        assertThat(statusOf(() -> decisions.review(d.id(), true, null, "Alice")))
                .isEqualTo(HttpStatus.CONFLICT);
        AlertDecision approved = decisions.review(d.id(), true, "Agreed", "bob");
        assertThat(approved.status()).isEqualTo("IN_FORCE");
        assertThat(approved.review().reviewer()).isEqualTo("bob");
        assertThat(trail.find(approved.review().auditId()).orElseThrow().entry().outcome())
                .isEqualTo("APPROVED");
        assertThat(marked("C-1").openMatches()).isZero();
        assertThat(store.list(null, true, null, 10)).isEmpty();
        assertThat(statusOf(() -> decisions.review(d.id(), false, null, "carol")))
                .isEqualTo(HttpStatus.CONFLICT);

        // A confirmation needs no review in this mode, and a rejected clearance never applies.
        Screened again = screen("Ivan Petrov", "C-3");
        AlertDecision rejected =
                decisions.decide(
                        again.auditId(), "OFAC_SDN", "1", "CLEARED", "Looks different", "alice");
        decisions.review(rejected.id(), false, "Same date of birth", "bob");
        assertThat(store.find(rejected.id()).orElseThrow().status()).isEqualTo("REJECTED");
        assertThat(marked("C-3").openMatches()).isEqualTo(1);

        assertThatThrownBy(() -> jdbc.update("UPDATE alert_decision SET note = 'x'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM alert_review"))
                .hasMessageContaining("append-only");
    }

    @Test
    void shouldKeepChangesOnClearedHitsOutOfTheMonitoringWebhook() {
        List<PortfolioMonitor.Run> posted = new ArrayList<>();
        MonitoringStore monitoring = new MonitoringStore(jdbc, transactions, json);
        PortfolioMonitor monitor =
                new PortfolioMonitor(
                        monitoring,
                        engine,
                        index,
                        new ScreeningMapper(),
                        properties,
                        recorder,
                        null,
                        posted::add,
                        decisions);
        try {
            UUID auditId =
                    monitor.add(
                                    "C-1",
                                    new ScreeningRequestDto("Ivan Petrov", null, null, null),
                                    "alice")
                            .customer()
                            .lastAuditId();
            decisions.decide(auditId, "OFAC_SDN", "1", "CLEARED", "Different person", "alice");

            // Delisted, then listed again unchanged: the new hit is cleared and not posted.
            SanctionedEntity record = index.findById("1").orElseThrow();
            index.replaceSource(ListSource.OFAC_SDN, List.of());
            assertThat(monitor.rescreenAll("DATASET").changes())
                    .extracting(MonitoringEvent::change)
                    .containsExactly("REMOVED");
            assertThat(posted).hasSize(1);
            index.replaceSource(ListSource.OFAC_SDN, List.of(record));
            PortfolioMonitor.Run back = monitor.rescreenAll("DATASET");
            assertThat(back.changes())
                    .extracting(MonitoringEvent::change, MonitoringEvent::cleared)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("NEW", true));
            assertThat(posted).hasSize(1);

            // Listed again with a change: the clearance lapses and the change is posted.
            index.replaceSource(
                    ListSource.OFAC_SDN, List.of(person("1", "Ivan Petrov", "New remark")));
            PortfolioMonitor.Run changed = monitor.rescreenAll("DATASET");
            assertThat(changed.changes())
                    .extracting(MonitoringEvent::change, MonitoringEvent::cleared)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("CHANGED", false));
            assertThat(posted).hasSize(2);
            assertThat(monitoring.events("C-1", null, 10))
                    .extracting(MonitoringEvent::cleared)
                    .containsExactly(false, false, true, false);
        } finally {
            monitor.close();
        }
    }
}
