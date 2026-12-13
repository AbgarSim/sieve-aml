package dev.sieve.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.mcp.SieveMcpServer.PromptDef;
import dev.sieve.mcp.SieveMcpServer.ToolDef;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.eclipse.jetty.ee11.servlet.FilterHolder;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The hosted form of the Sieve MCP server: MCP over Streamable HTTP at {@code /mcp}, stateless, so
 * any number of copies can sit behind one address. The process keeps the snapshot and its matching
 * indexes in memory for as long as it runs, so every question after start-up is answered at once.
 *
 * <p>It is meant to be public and anonymous, so it is read-only, limits each client's request rate
 * and the number of requests in progress, and caps the request size. Tool arguments (the names
 * screened) are never logged.
 *
 * <pre>
 *   java -jar sieve-mcp.jar --port 8080
 *   # MCP endpoint http://localhost:8080/mcp, health http://localhost:8080/health
 * </pre>
 */
final class SieveHttpServer {

    private static final Logger log = LoggerFactory.getLogger(SieveHttpServer.class);

    /** Path of the MCP endpoint. */
    static final String MCP_PATH = "/mcp";

    /** Largest request body accepted: a full screen_names batch fits many times over. */
    static final int MAX_REQUEST_BYTES = 256 * 1024;

    /** How long a request waits for a free slot before the server answers that it is busy. */
    private static final Duration SLOT_WAIT = Duration.ofSeconds(10);

    /** How often the snapshot age is checked, so the nightly data loads without a question. */
    private static final Duration REFRESH_CHECK = Duration.ofMinutes(10);

    /**
     * Settings of the hosted server.
     *
     * @param port the port to listen on, 0 for any free port
     * @param perMinute requests per minute per client once its burst is spent
     * @param burst requests a client may make at once
     * @param maxConcurrent requests answered at the same time across all clients
     * @param clientIpHeader header carrying the client's address when behind a proxy that sets it
     *     (such as {@code Fly-Client-IP}), or null to use the connection's address
     */
    record Settings(int port, int perMinute, int burst, int maxConcurrent, String clientIpHeader) {

        Settings {
            if (port < 0 || port > 65535) {
                throw new IllegalArgumentException("port must be 0-65535");
            }
            if (maxConcurrent < 1) {
                throw new IllegalArgumentException("maxConcurrent must be at least 1");
            }
        }
    }

    private final Server jetty;
    private final McpStatelessSyncServer mcp;
    private final ScheduledExecutorService timer;

    private SieveHttpServer(Server jetty, McpStatelessSyncServer mcp, ScheduledExecutorService t) {
        this.jetty = jetty;
        this.mcp = mcp;
        this.timer = t;
    }

    /**
     * Builds and starts the hosted server, and starts loading the data.
     *
     * @param data the data to answer from
     * @param mapper the JSON mapper
     * @param settings the server's settings
     * @return the running server
     * @throws Exception if the server cannot start, such as when the port is taken
     */
    static SieveHttpServer start(SieveData data, ObjectMapper mapper, Settings settings)
            throws Exception {
        Objects.requireNonNull(data, "data must not be null");
        Objects.requireNonNull(settings, "settings must not be null");
        JacksonMcpJsonMapper json = new JacksonMcpJsonMapper(mapper);
        HttpServletStatelessServerTransport transport =
                HttpServletStatelessServerTransport.builder()
                        .jsonMapper(json)
                        .messageEndpoint(MCP_PATH)
                        .maxRequestSize(MAX_REQUEST_BYTES)
                        .build();
        McpStatelessSyncServer mcp = mcpServer(transport, new SieveTools(data, mapper), json);

        RateLimiter limiter =
                new RateLimiter(settings.perMinute(), settings.burst(), Clock.systemUTC());
        ServletContextHandler context = new ServletContextHandler();
        context.setContextPath("/");
        context.addFilter(
                new FilterHolder(
                        new GuardFilter(
                                limiter,
                                new Semaphore(settings.maxConcurrent(), true),
                                settings.clientIpHeader())),
                MCP_PATH,
                EnumSet.of(jakarta.servlet.DispatcherType.REQUEST));
        context.addServlet(new ServletHolder(transport), MCP_PATH);
        context.addServlet(new ServletHolder(new HealthServlet(data, mapper)), "/health");
        context.addServlet(new ServletHolder(new RootServlet()), "/");

        QueuedThreadPool threads = new QueuedThreadPool(settings.maxConcurrent() * 2 + 16);
        threads.setName("sieve-mcp-http");
        Server jetty = new Server(threads);
        ServerConnector connector = new ServerConnector(jetty);
        connector.setPort(settings.port());
        connector.setIdleTimeout(Duration.ofSeconds(60).toMillis());
        jetty.addConnector(connector);
        jetty.setHandler(context);
        jetty.setStopTimeout(Duration.ofSeconds(10).toMillis());
        jetty.start();

        ScheduledExecutorService timer =
                Executors.newSingleThreadScheduledExecutor(
                        r -> Thread.ofPlatform().daemon().name("sieve-mcp-timer").unstarted(r));
        // Loads the data now, then checks its age regularly so each night's lists are picked up
        // in the background whether or not questions arrive
        timer.scheduleWithFixedDelay(
                () -> {
                    try {
                        data.current();
                    } catch (RuntimeException e) {
                        log.error("Could not load the data [error={}]", e.getMessage());
                    }
                },
                0,
                REFRESH_CHECK.toSeconds(),
                TimeUnit.SECONDS);
        timer.scheduleWithFixedDelay(limiter::evictIdle, 5, 5, TimeUnit.MINUTES);
        log.info(
                "Sieve MCP server listening [port={}, path={}, perMinute={}, burst={},"
                        + " maxConcurrent={}]",
                connector.getLocalPort(),
                MCP_PATH,
                settings.perMinute(),
                settings.burst(),
                settings.maxConcurrent());
        return new SieveHttpServer(jetty, mcp, timer);
    }

    /** The port the server listens on. */
    int port() {
        return ((ServerConnector) jetty.getConnectors()[0]).getLocalPort();
    }

    /** Waits until the server stops. */
    void join() throws InterruptedException {
        jetty.join();
    }

    /** Stops the server. */
    void stop() throws Exception {
        timer.shutdownNow();
        mcp.close();
        jetty.stop();
    }

    private static McpStatelessSyncServer mcpServer(
            HttpServletStatelessServerTransport transport,
            SieveTools tools,
            JacksonMcpJsonMapper json) {
        return McpServer.sync(transport)
                .jsonMapper(json)
                .serverInfo("sieve", SieveMcpServer.VERSION)
                .instructions(SieveMcpServer.INSTRUCTIONS)
                .requestTimeout(Duration.ofSeconds(60))
                .immediateExecution(true)
                .capabilities(
                        McpSchema.ServerCapabilities.builder()
                                .tools(false)
                                .resources(false, false)
                                .prompts(false)
                                .build())
                .tools(
                        SieveMcpServer.toolDefinitions(tools, json).stream()
                                .map(SieveHttpServer::statelessTool)
                                .toList())
                .resources(
                        new McpStatelessServerFeatures.SyncResourceSpecification(
                                SieveMcpServer.guideResource(),
                                (context, request) -> SieveMcpServer.readGuide()))
                .prompts(
                        SieveMcpServer.promptDefinitions().stream()
                                .map(SieveHttpServer::statelessPrompt)
                                .toList())
                .build();
    }

    private static McpStatelessServerFeatures.SyncToolSpecification statelessTool(ToolDef def) {
        String name = def.tool().name();
        return McpStatelessServerFeatures.SyncToolSpecification.builder()
                .tool(def.tool())
                .callHandler(
                        (context, request) -> {
                            long start = System.nanoTime();
                            McpSchema.CallToolResult result =
                                    def.handler().apply(request.arguments());
                            // The tool and the time only: arguments hold the names screened
                            log.info(
                                    "Tool call [tool={}, ms={}, error={}]",
                                    name,
                                    (System.nanoTime() - start) / 1_000_000,
                                    Boolean.TRUE.equals(result.isError()));
                            return result;
                        })
                .build();
    }

    private static McpStatelessServerFeatures.SyncPromptSpecification statelessPrompt(
            PromptDef def) {
        return new McpStatelessServerFeatures.SyncPromptSpecification(
                def.prompt(), (context, request) -> def.render().apply(request.arguments()));
    }

    /**
     * Guards the MCP endpoint: answers browser preflight requests, limits each client's rate and
     * the requests in progress.
     */
    static final class GuardFilter implements Filter {

        private final RateLimiter limiter;
        private final Semaphore slots;
        private final String clientIpHeader;

        GuardFilter(RateLimiter limiter, Semaphore slots, String clientIpHeader) {
            this.limiter = limiter;
            this.slots = slots;
            this.clientIpHeader =
                    clientIpHeader == null || clientIpHeader.isBlank() ? null : clientIpHeader;
        }

        @Override
        public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
                throws IOException, ServletException {
            HttpServletRequest request = (HttpServletRequest) req;
            HttpServletResponse response = (HttpServletResponse) res;
            // Browser-based MCP clients and inspectors call from other origins; nothing here
            // depends on cookies or credentials, so any origin may read the answers
            response.setHeader("Access-Control-Allow-Origin", "*");
            response.setHeader("Access-Control-Expose-Headers", "Mcp-Session-Id, Retry-After");
            if ("OPTIONS".equals(request.getMethod())) {
                response.setHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
                response.setHeader(
                        "Access-Control-Allow-Headers",
                        "Content-Type, Accept, Authorization, Mcp-Session-Id,"
                                + " Mcp-Protocol-Version, Last-Event-ID");
                response.setHeader("Access-Control-Max-Age", "86400");
                response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                return;
            }
            Duration wait = limiter.acquire(clientOf(request));
            if (!wait.isZero()) {
                response.setHeader("Retry-After", Long.toString(Math.max(1, wait.toSeconds() + 1)));
                reject(
                        response,
                        429,
                        "Too many requests from your address. Sieve's public server allows a"
                                + " limited rate per client; try again shortly, or run"
                                + " sieve-mcp locally for bulk screening.");
                return;
            }
            boolean acquired;
            try {
                acquired = slots.tryAcquire(SLOT_WAIT.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                acquired = false;
            }
            if (!acquired) {
                response.setHeader("Retry-After", "5");
                reject(response, 503, "Sieve's public server is busy; try again shortly.");
                return;
            }
            try {
                chain.doFilter(req, res);
            } finally {
                slots.release();
            }
        }

        private String clientOf(HttpServletRequest request) {
            if (clientIpHeader != null) {
                String forwarded = request.getHeader(clientIpHeader);
                if (forwarded != null && !forwarded.isBlank()) {
                    return forwarded.strip();
                }
            }
            return request.getRemoteAddr();
        }

        private static void reject(HttpServletResponse response, int status, String message)
                throws IOException {
            response.setStatus(status);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            // A JSON-RPC error without an id, which MCP clients show as the message
            String body =
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32000,\"message\":"
                            + quote(message)
                            + "}}";
            response.getWriter().write(body);
        }

        private static String quote(String text) {
            return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
    }

    /**
     * {@code /health}: 200 once the data is loaded and indexed, 503 before, so a host only sends
     * traffic to a copy that answers screenings at once.
     */
    static final class HealthServlet extends HttpServlet {

        private final transient SieveData data;
        private final transient ObjectMapper mapper;

        HealthServlet(SieveData data, ObjectMapper mapper) {
            this.data = data;
            this.mapper = mapper;
        }

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response)
                throws IOException {
            boolean ready = data.isReady();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", ready ? "ok" : "loading");
            data.loaded()
                    .ifPresent(
                            s -> {
                                body.put("records", s.size());
                                body.put("generatedAt", s.generatedAt());
                            });
            Runtime rt = Runtime.getRuntime();
            body.put("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024));
            body.put("heapMaxMb", rt.maxMemory() / (1024 * 1024));
            body.put("version", SieveMcpServer.VERSION);
            response.setStatus(ready ? 200 : 503);
            response.setContentType("application/json");
            response.setHeader("Cache-Control", "no-store");
            response.getOutputStream().write(mapper.writeValueAsBytes(body));
        }
    }

    /** {@code /}: tells a person who opens the address in a browser what it is. */
    static final class RootServlet extends HttpServlet {

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response)
                throws IOException {
            if (!"/".equals(request.getRequestURI())) {
                response.sendError(404);
                return;
            }
            response.setContentType("text/plain");
            response.setCharacterEncoding("UTF-8");
            response.getOutputStream()
                    .write(
                            ("Sieve MCP server: sanctions and watch-list screening for AI"
                                            + " assistants.\n\n"
                                            + "Add this address to your MCP client as a remote"
                                            + " (Streamable HTTP) server:\n"
                                            + "  https://"
                                            + request.getServerName()
                                            + MCP_PATH
                                            + "\n\n"
                                            + "Results are candidates for a person to review,"
                                            + " never a verdict.\n"
                                            + "Docs: https://github.com/AbgarSim/sieve-aml/tree/main/sieve-mcp\n")
                                    .getBytes(StandardCharsets.UTF_8));
        }
    }
}
