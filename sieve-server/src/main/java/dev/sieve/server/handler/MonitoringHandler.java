package dev.sieve.server.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.monitoring.MonitoredCustomer;
import dev.sieve.store.monitoring.MonitoringEvent;
import dev.sieve.store.monitoring.MonitoringStore;
import dev.sieve.store.monitoring.PortfolioMonitor;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.RoutingContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles /api/v1/monitoring on the Vert.x server (roadmap 4.3): the monitored portfolio, its
 * change log, a manual run and the status. Same paths, fields and bearer token as the Spring
 * server; needs a database.
 */
public final class MonitoringHandler {

    private static final Logger log = LoggerFactory.getLogger(MonitoringHandler.class);
    private static final int MAX_PAGE = 500;
    private static final int MAX_REFERENCE = 255;

    private final Optional<PortfolioMonitor> monitor;
    private final Optional<MonitoringStore> store;
    private final boolean webhook;
    private final StoreAccess access;
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param monitor the monitor, empty when no database is configured
     * @param store the portfolio, empty when no database is configured
     * @param webhook whether a webhook is set, for the status
     * @param token the bearer token callers must send; blank keeps the endpoints closed
     * @param objectMapper reads requests and writes responses
     */
    public MonitoringHandler(
            Optional<PortfolioMonitor> monitor,
            Optional<MonitoringStore> store,
            boolean webhook,
            String token,
            ObjectMapper objectMapper) {
        this.monitor = monitor;
        this.store = store;
        this.webhook = webhook;
        this.access =
                new StoreAccess(
                        monitor.isPresent() && store.isPresent(),
                        token,
                        "Monitoring needs a database: set SIEVE_DATABASE_URL");
        this.objectMapper = objectMapper;
    }

    /**
     * PUT /api/v1/monitoring/customers/:reference: adds or updates a customer with the name
     * screening request it is monitored with, and screens it now (201 when added, 200 when
     * updated).
     */
    @SuppressWarnings("unchecked")
    public void handlePut(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String reference;
        Map<String, Object> request;
        try {
            reference = checked(ctx.pathParam("reference"));
            Buffer buffer = ctx.body() == null ? null : ctx.body().buffer();
            if (buffer == null || buffer.length() == 0) {
                throw new IllegalArgumentException("A JSON body is required");
            }
            Object body;
            try {
                body = objectMapper.readValue(buffer.getBytes(), Object.class);
            } catch (java.io.IOException e) {
                throw new IllegalArgumentException("The body is not valid JSON");
            }
            if (!(body instanceof Map<?, ?>)) {
                throw new IllegalArgumentException("The body must be a JSON object");
            }
            request = (Map<String, Object>) body;
            // Refuse what the screening itself would refuse, before anything is stored
            Object threshold = request.get("threshold");
            if (threshold != null
                    && (!(threshold instanceof Number n)
                            || n.doubleValue() < 0
                            || n.doubleValue() > 1)) {
                throw new IllegalArgumentException("threshold must be between 0.0 and 1.0");
            }
            ScreeningHandler.nameRequest(request, 0.0);
        } catch (IllegalArgumentException | ClassCastException e) {
            StoreAccess.error(ctx.response(), 400, String.valueOf(e.getMessage()));
            return;
        }
        String actor = ctx.request().getHeader(ScreeningHandler.ACTOR_HEADER);
        run(
                ctx,
                () -> {
                    PortfolioMonitor.Added added =
                            monitor.orElseThrow().monitor(reference, request, actor);
                    return new Reply(
                            "ADDED".equals(added.cause()) ? 201 : 200,
                            view(added.customer(), added.hits(), added.changes()));
                });
    }

    /** GET /api/v1/monitoring/customers/:reference: one customer with its current hits, or 404. */
    public void handleGet(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String reference = ctx.pathParam("reference");
        run(
                ctx,
                () -> {
                    MonitoringStore s = store.orElseThrow();
                    MonitoredCustomer c =
                            s.find(reference)
                                    .orElseThrow(
                                            () ->
                                                    new StoreRequestException(
                                                            StoreRequestException.NOT_FOUND,
                                                            "No monitored customer " + reference));
                    return new Reply(200, view(c, s.hits(reference), null));
                });
    }

    /** GET /api/v1/monitoring/customers: customers by reference, paged with after and limit. */
    public void handleList(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String after = blankToNull(ctx.request().getParam("after"));
        int limit;
        try {
            limit = limit(ctx);
        } catch (NumberFormatException e) {
            StoreAccess.error(ctx.response(), 400, "Invalid parameter: " + e.getMessage());
            return;
        }
        run(
                ctx,
                () -> {
                    List<MonitoredCustomer> customers = store.orElseThrow().list(after, limit);
                    Map<String, Object> page = new LinkedHashMap<>();
                    page.put("customers", customers);
                    page.put(
                            "next",
                            customers.size() < limit
                                    ? null
                                    : customers.get(customers.size() - 1).reference());
                    return new Reply(200, page);
                });
    }

    /**
     * DELETE /api/v1/monitoring/customers/:reference: stops monitoring a customer (204), or 404.
     */
    public void handleDelete(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String reference = ctx.pathParam("reference");
        run(
                ctx,
                () -> {
                    if (!store.orElseThrow().delete(reference)) {
                        throw new StoreRequestException(
                                StoreRequestException.NOT_FOUND,
                                "No monitored customer " + reference);
                    }
                    return new Reply(204, null);
                });
    }

    /** GET /api/v1/monitoring/events: the change log, oldest first, paged with after and limit. */
    public void handleEvents(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        String reference = blankToNull(ctx.request().getParam("reference"));
        Long after;
        int limit;
        try {
            String a = blankToNull(ctx.request().getParam("after"));
            after = a == null ? null : Long.parseLong(a);
            limit = limit(ctx);
        } catch (NumberFormatException e) {
            StoreAccess.error(ctx.response(), 400, "Invalid parameter: " + e.getMessage());
            return;
        }
        run(
                ctx,
                () -> {
                    List<MonitoringEvent> events =
                            store.orElseThrow().events(reference, after, limit);
                    Map<String, Object> page = new LinkedHashMap<>();
                    page.put("events", events);
                    page.put(
                            "next",
                            events.size() < limit ? null : events.get(events.size() - 1).id());
                    return new Reply(200, page);
                });
    }

    /** POST /api/v1/monitoring/run: re-screens every customer now and answers with the run. */
    public void handleRun(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        run(ctx, () -> new Reply(200, monitor.orElseThrow().rescreenAll("MANUAL")));
    }

    /** GET /api/v1/monitoring/status: whether monitoring is on, the count and the last run. */
    public void handleStatus(RoutingContext ctx) {
        if (!access.allowed(ctx)) {
            return;
        }
        run(ctx, () -> new Reply(200, monitor.orElseThrow().status(webhook)));
    }

    private static Map<String, Object> view(
            MonitoredCustomer customer, Object hits, List<MonitoringEvent> changes) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("customer", customer);
        view.put("hits", hits);
        if (changes != null) {
            view.put("changes", changes);
        }
        return view;
    }

    private static String checked(String reference) {
        String ref = reference == null ? "" : reference.trim();
        if (ref.isEmpty() || ref.length() > MAX_REFERENCE) {
            throw new IllegalArgumentException(
                    "reference must be 1 to " + MAX_REFERENCE + " characters");
        }
        return ref;
    }

    private static int limit(RoutingContext ctx) {
        String l = blankToNull(ctx.request().getParam("limit"));
        return Math.max(1, Math.min(MAX_PAGE, l == null ? 100 : Integer.parseInt(l)));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private record Reply(int status, Object body) {}

    private interface Work {
        Reply run() throws Exception;
    }

    private void run(RoutingContext ctx, Work work) {
        ctx.vertx()
                .executeBlocking(
                        () -> {
                            Reply reply = work.run();
                            return new Object[] {
                                reply.status(),
                                reply.body() == null
                                        ? null
                                        : objectMapper.writeValueAsBytes(reply.body())
                            };
                        },
                        false)
                .onSuccess(
                        out -> {
                            int status = (Integer) out[0];
                            byte[] bytes = (byte[]) out[1];
                            if (bytes == null) {
                                ctx.response().setStatusCode(status).end();
                                return;
                            }
                            ctx.response()
                                    .setStatusCode(status)
                                    .putHeader("content-type", "application/json")
                                    .putHeader("content-length", String.valueOf(bytes.length))
                                    .end(Buffer.buffer(bytes));
                        })
                .onFailure(
                        e -> {
                            if (e instanceof StoreRequestException refused) {
                                StoreAccess.error(
                                        ctx.response(), refused.status(), refused.getMessage());
                            } else {
                                log.error("Monitoring request failed", e);
                                StoreAccess.error(
                                        ctx.response(), 500, String.valueOf(e.getMessage()));
                            }
                        });
    }
}
