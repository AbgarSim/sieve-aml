package dev.sieve.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The HTTP side: {@code GET /events} (JSON of the items held and each source's state), {@code GET
 * /events/stream} (Server-Sent Events: a {@code snapshot} on connect, then one {@code item} per new
 * item and a comment line as heartbeat) and {@code GET /health}.
 */
final class EventsHttp implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(EventsHttp.class);

    /** Open streams at most; one more is refused with 503. */
    static final int MAX_STREAMS = 2000;

    /** Items a slow reader can fall behind by before its stream is closed. */
    static final int MAX_BACKLOG = 500;

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpServer server;
    private final EventStore store;
    private final Poller poller;
    private final Set<String> origins;
    private final Duration heartbeat;
    private final Clock clock;

    EventsHttp(
            int port,
            EventStore store,
            Poller poller,
            Set<String> origins,
            Duration heartbeat,
            Clock clock)
            throws IOException {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.poller = Objects.requireNonNull(poller, "poller must not be null");
        this.origins = Set.copyOf(origins);
        this.heartbeat = Objects.requireNonNull(heartbeat, "heartbeat must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/health", this::health);
        server.createContext("/events/stream", this::stream);
        server.createContext("/events", this::events);
    }

    void start() {
        server.start();
        log.info("Live events listening [port={}]", port());
    }

    int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void health(HttpExchange ex) throws IOException {
        if (!preflight(ex)) {
            send(ex, 200, "text/plain", "ok");
        }
    }

    private void events(HttpExchange ex) throws IOException {
        if (preflight(ex)) {
            return;
        }
        if (!"/events".equals(ex.getRequestURI().getPath())) {
            send(ex, 404, "text/plain", "not found");
            return;
        }
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        send(ex, 200, "application/json", mapper.writeValueAsString(snapshot()));
    }

    private void stream(HttpExchange ex) throws IOException {
        if (preflight(ex)) {
            return;
        }
        if (store.listenerCount() >= MAX_STREAMS) {
            send(ex, 503, "text/plain", "too many streams");
            return;
        }
        BlockingQueue<LiveEvent> queue = new LinkedBlockingQueue<>(MAX_BACKLOG);
        Consumer<LiveEvent> listener = queue::offer;
        store.listen(listener);
        try {
            ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            ex.getResponseHeaders().set("Cache-Control", "no-cache");
            ex.getResponseHeaders().set("X-Accel-Buffering", "no");
            ex.sendResponseHeaders(200, 0);
            OutputStream out = ex.getResponseBody();
            write(out, "retry: 10000\nevent: snapshot\ndata: " + json(snapshot()) + "\n\n");
            while (true) {
                LiveEvent e = queue.poll(heartbeat.toMillis(), TimeUnit.MILLISECONDS);
                if (e == null) {
                    write(out, ": " + clock.instant() + "\n\n");
                } else {
                    write(out, "id: " + e.id() + "\nevent: item\ndata: " + json(item(e)) + "\n\n");
                }
                if (queue.remainingCapacity() == 0) {
                    break;
                }
            }
        } catch (IOException | InterruptedException e) {
            // The reader went away
        } finally {
            store.unlisten(listener);
            ex.close();
        }
    }

    ObjectNode snapshot() {
        ObjectNode root = mapper.createObjectNode();
        root.put("generatedAt", clock.instant().toString());
        ArrayNode sources = root.putArray("sources");
        for (Poller.Status s : poller.status()) {
            ObjectNode n = sources.addObject();
            n.put("id", s.name());
            n.put("intervalSeconds", s.intervalSeconds());
            s.lastOk().ifPresent(t -> n.put("lastOk", t.toString()));
            s.lastError().ifPresent(e -> n.put("error", e));
            n.put("items", s.items());
        }
        ArrayNode items = root.putArray("items");
        List<LiveEvent> recent = store.recent();
        recent.forEach(e -> items.add(item(e)));
        return root;
    }

    ObjectNode item(LiveEvent e) {
        ObjectNode n = mapper.createObjectNode();
        n.put("id", e.id());
        n.put("type", e.type().name());
        n.put("source", e.source());
        n.put("title", e.title());
        n.put("url", e.url());
        e.published().ifPresent(d -> n.put("published", d.toString()));
        n.put("seenAt", e.seenAt().toString());
        if (e.seeded()) {
            n.put("seeded", true);
        }
        n.put("verified", e.verified());
        e.image().ifPresent(v -> n.put("image", v));
        e.programs().forEach(n.putArray("programs")::add);
        if (e.programs().isEmpty()) {
            n.putArray("programs");
        }
        e.targets().forEach(n.putArray("targets")::add);
        if (e.targets().isEmpty()) {
            n.putArray("targets");
        }
        return n;
    }

    private String json(ObjectNode node) throws IOException {
        return mapper.writeValueAsString(node);
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** Sets the CORS headers; answers a preflight request and returns whether it did. */
    private boolean preflight(HttpExchange ex) throws IOException {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin != null && (origins.contains("*") || origins.contains(origin))) {
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
            ex.getResponseHeaders().set("Vary", "Origin");
        }
        if ("OPTIONS".equals(ex.getRequestMethod())) {
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, OPTIONS");
            ex.getResponseHeaders().set("Access-Control-Max-Age", "86400");
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return true;
        }
        if (!"GET".equals(ex.getRequestMethod())) {
            send(ex, 405, "text/plain", "method not allowed");
            return true;
        }
        return false;
    }

    private static void send(HttpExchange ex, int status, String type, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
