package dev.sieve.server.controller;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.monitoring.MonitoredCustomer;
import dev.sieve.server.monitoring.MonitoringEvent;
import dev.sieve.server.monitoring.MonitoringHit;
import dev.sieve.server.monitoring.MonitoringStore;
import dev.sieve.server.monitoring.PortfolioMonitor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ongoing monitoring of a customer portfolio (roadmap 4.3). Behind the same bearer token as the
 * audit trail, since the portfolio names customers.
 */
@RestController
@RequestMapping("/api/v1/monitoring")
@Tag(name = "Monitoring", description = "Customers re-screened after every dataset change")
public class MonitoringController {

    private static final int MAX_LIMIT = 500;
    private static final int MAX_REFERENCE = 255;

    private final PortfolioMonitor monitor;
    private final MonitoringStore store;
    private final SieveProperties properties;

    /**
     * Creates the controller.
     *
     * @param monitor screens and re-screens customers
     * @param store the portfolio
     * @param properties the monitoring settings
     */
    public MonitoringController(
            PortfolioMonitor monitor, MonitoringStore store, SieveProperties properties) {
        this.monitor = monitor;
        this.store = store;
        this.properties = properties;
    }

    /**
     * A customer with the hits it has now.
     *
     * @param customer the customer
     * @param hits its hits, best first
     * @param changes how the hits changed with this call; only when adding or updating
     */
    public record CustomerView(
            MonitoredCustomer customer, List<MonitoringHit> hits, List<MonitoringEvent> changes) {}

    /**
     * One page of customers.
     *
     * @param customers the customers in reference order
     * @param next pass as {@code after} for the next page; {@code null} on the last page
     */
    public record CustomerPage(List<MonitoredCustomer> customers, String next) {}

    /**
     * One page of changes.
     *
     * @param events the changes, oldest first
     * @param next pass as {@code after} for the next page; {@code null} on the last page
     */
    public record EventPage(List<MonitoringEvent> events, Long next) {}

    /**
     * Adds a customer to the portfolio, or replaces the request of one already there, and screens
     * it now.
     *
     * @param reference the caller's customer id
     * @param request the screening request to monitor the customer with
     * @param actor who asks, stored in the audit trail
     * @return 201 with the customer and its hits when added, 200 when updated
     */
    @PutMapping("/customers/{reference}")
    @Operation(
            summary = "Monitor a customer",
            description =
                    "Screens the customer now and stores it, so it is re-screened after every"
                            + " dataset change. Calling it again replaces the request.")
    public ResponseEntity<CustomerView> put(
            @PathVariable String reference,
            @Valid @RequestBody ScreeningRequestDto request,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false)
                    String actor) {
        String ref = checked(reference);
        PortfolioMonitor.Added added = monitor.add(ref, request, actor);
        return ResponseEntity.status(
                        "ADDED".equals(added.cause()) ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new CustomerView(added.customer(), added.hits(), added.changes()));
    }

    /**
     * Shows one customer and its current hits.
     *
     * @param reference the customer's id
     * @return the customer, or 404
     */
    @GetMapping("/customers/{reference}")
    @Operation(summary = "Show a monitored customer and its current hits")
    public ResponseEntity<CustomerView> get(@PathVariable String reference) {
        return store.find(reference)
                .map(c -> ResponseEntity.ok(new CustomerView(c, store.hits(reference), null)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Lists monitored customers.
     *
     * @param after only references after this one
     * @param limit page size, at most 500
     * @return one page
     */
    @GetMapping("/customers")
    @Operation(summary = "List monitored customers")
    public CustomerPage list(
            @RequestParam(required = false) String after,
            @RequestParam(defaultValue = "100") int limit) {
        int n = Math.max(1, Math.min(MAX_LIMIT, limit));
        List<MonitoredCustomer> customers = store.list(after, n);
        return new CustomerPage(
                customers,
                customers.size() < n ? null : customers.get(customers.size() - 1).reference());
    }

    /**
     * Stops monitoring a customer. Its logged changes and audit records stay.
     *
     * @param reference the customer's id
     * @return 204, or 404 when it was not monitored
     */
    @DeleteMapping("/customers/{reference}")
    @Operation(summary = "Stop monitoring a customer")
    public ResponseEntity<Void> delete(@PathVariable String reference) {
        return store.delete(reference)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /**
     * Lists changes in customers' hits, oldest first; poll with {@code after} set to the last
     * {@code next} to get only what is new.
     *
     * @param reference only this customer's changes
     * @param after only changes after this position
     * @param limit page size, at most 500
     * @return one page
     */
    @GetMapping("/events")
    @Operation(summary = "List new, changed and removed hits")
    public EventPage events(
            @RequestParam(required = false) String reference,
            @RequestParam(required = false) Long after,
            @RequestParam(defaultValue = "100") int limit) {
        int n = Math.max(1, Math.min(MAX_LIMIT, limit));
        List<MonitoringEvent> events = store.events(reference, after, n);
        return new EventPage(events, events.size() < n ? null : events.get(events.size() - 1).id());
    }

    /**
     * Re-screens every customer now and waits for the result.
     *
     * @return what the run found
     */
    @PostMapping("/run")
    @Operation(summary = "Re-screen every monitored customer now")
    public PortfolioMonitor.Run run() {
        return monitor.rescreenAll("MANUAL");
    }

    /**
     * Shows the portfolio size, the settings and the last run.
     *
     * @return the status
     */
    @GetMapping("/status")
    @Operation(summary = "Show the monitoring status and the last run")
    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("enabled", properties.monitoring().enabled());
        status.put("webhook", !properties.monitoring().webhookUrl().isBlank());
        status.put("customers", store.count());
        monitor.lastRun()
                .ifPresent(
                        r -> {
                            Map<String, Object> last = new LinkedHashMap<>();
                            last.put("runId", r.runId());
                            last.put("cause", r.cause());
                            last.put("datasetVersion", r.datasetVersion());
                            last.put("startedAt", r.startedAt());
                            last.put("durationMs", r.durationMs());
                            last.put("screened", r.screened());
                            last.put("failed", r.failed());
                            last.put("changes", r.changes().size());
                            status.put("lastRun", last);
                        });
        return status;
    }

    private static String checked(String reference) {
        String ref = reference == null ? "" : reference.trim();
        if (ref.isEmpty() || ref.length() > MAX_REFERENCE) {
            throw new IllegalArgumentException(
                    "reference must be 1 to " + MAX_REFERENCE + " characters");
        }
        return ref;
    }
}
