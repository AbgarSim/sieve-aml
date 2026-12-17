package dev.sieve.server.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.match.EvidenceWeights;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveConfiguration;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.mapper.ScreeningMapper;
import dev.sieve.store.audit.AuditRecord;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.monitoring.MonitoringEvent;
import dev.sieve.store.monitoring.MonitoringHit;
import dev.sieve.store.monitoring.MonitoringStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Monitors customers on a real PostgreSQL database while the screened data changes. Set {@code
 * SIEVE_TEST_DB_URL} to run it; CI provides one.
 */
class PortfolioMonitorIT {

    private JdbcTemplate jdbc;
    private AuditTrail trail;
    private MonitoringStore store;
    private InMemoryEntityIndex index;
    private PortfolioMonitor monitor;
    private final List<PortfolioMonitor.Run> posted = new ArrayList<>();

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
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        trail = new AuditTrail(jdbc, transactions);
        store = new MonitoringStore(jdbc, transactions, json);
        index = new InMemoryEntityIndex();
        index.add(person("1", "Ivan Petrov", null));

        var engine = SieveConfiguration.compositeEngine(EvidenceWeights.standard());
        ObjectProvider<BuildProperties> build = mock(ObjectProvider.class);
        ScreeningAuditRecorder recorder =
                new ScreeningAuditRecorder(trail, index, engine, json, build);
        SieveProperties properties = mock(SieveProperties.class);
        when(properties.screening())
                .thenReturn(new SieveProperties.ScreeningProperties(0.8, 50, null, null));
        when(properties.monitoring())
                .thenReturn(new SieveProperties.MonitoringProperties(true, ""));
        monitor =
                new PortfolioMonitor(
                        store,
                        engine,
                        index,
                        new ScreeningMapper(),
                        properties,
                        recorder,
                        null,
                        posted::add,
                        null);
    }

    @AfterEach
    void tearDown() {
        if (monitor != null) {
            monitor.close();
        }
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

    private static ScreeningRequestDto request(String name) {
        return new ScreeningRequestDto(name, null, null, null);
    }

    @Test
    void shouldReportNewChangedAndRemovedHitsAsTheDataChanges() {
        PortfolioMonitor.Added added = monitor.add("C-1", request("Ivan Petrov"), "alice");
        monitor.add("C-2", request("Zebulon Quartermaine"), "alice");

        assertThat(added.cause()).isEqualTo("ADDED");
        assertThat(added.hits()).extracting(MonitoringHit::entityId).containsExactly("1");
        assertThat(added.changes())
                .extracting(MonitoringEvent::change, MonitoringEvent::cause)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("NEW", "ADDED"));
        AuditRecord audited = trail.find(added.customer().lastAuditId()).orElseThrow();
        assertThat(audited.entry().kind()).isEqualTo("MONITORING");
        assertThat(audited.entry().reference()).isEqualTo("C-1");
        assertThat(audited.entry().actor()).isEqualTo("alice");

        // Nothing changed: a run finds nothing and posts nothing.
        PortfolioMonitor.Run quiet = monitor.rescreenAll("MANUAL");
        assertThat(quiet.screened()).isEqualTo(2);
        assertThat(quiet.changes()).isEmpty();
        assertThat(posted).isEmpty();

        // The list changes record 1 and adds record 2 with the same name.
        index.replaceSource(
                ListSource.OFAC_SDN,
                List.of(
                        person("1", "Ivan Petrov", "Also known for shipping"),
                        person("2", "Ivan Petrov", null)));
        PortfolioMonitor.Run run = monitor.rescreenAll("DATASET");

        assertThat(run.changes())
                .extracting(MonitoringEvent::reference, MonitoringEvent::change, e -> e.entityId())
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("C-1", "CHANGED", "1"),
                        org.assertj.core.groups.Tuple.tuple("C-1", "NEW", "2"));
        assertThat(run.changes()).allSatisfy(e -> assertThat(e.runId()).isEqualTo(run.runId()));
        assertThat(posted).containsExactly(run);
        AuditRecord rescreen = trail.find(run.changes().get(0).auditId()).orElseThrow();
        assertThat(rescreen.entry().kind()).isEqualTo("MONITORING");
        assertThat(rescreen.entry().batchId()).isEqualTo(run.runId());
        assertThat(rescreen.entry().actor()).isEqualTo(PortfolioMonitor.MONITORING_ACTOR);
        assertThat(store.hits("C-1")).extracting(MonitoringHit::entityId).contains("1", "2");

        // Both records are delisted.
        index.replaceSource(ListSource.OFAC_SDN, List.of());
        PortfolioMonitor.Run delisted = monitor.rescreenAll("DATASET");
        assertThat(delisted.changes())
                .extracting(MonitoringEvent::change)
                .containsExactly("REMOVED", "REMOVED");
        assertThat(store.hits("C-1")).isEmpty();

        assertThat(store.events("C-1", null, 100))
                .extracting(MonitoringEvent::change)
                .containsExactly("NEW", "CHANGED", "NEW", "REMOVED", "REMOVED");
        assertThat(trail.verify().intact()).isTrue();
    }

    @Test
    void shouldKeepTheChangeLogWhenACustomerIsRemoved() {
        monitor.add("C-1", request("Ivan Petrov"), null);
        PortfolioMonitor.Added updated = monitor.add("C-1", request("Ivan Petrov"), null);
        assertThat(updated.cause()).isEqualTo("UPDATED");
        assertThat(updated.changes()).isEmpty();

        assertThat(store.delete("C-1")).isTrue();
        assertThat(store.find("C-1")).isEmpty();
        assertThat(store.hits("C-1")).isEmpty();
        assertThat(store.events("C-1", null, 10)).hasSize(1);
        assertThat(monitor.rescreenAll("MANUAL").screened()).isZero();

        assertThatThrownBy(() -> jdbc.update("DELETE FROM monitoring_event"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("UPDATE monitoring_event SET name = 'x'"))
                .hasMessageContaining("append-only");
    }
}
