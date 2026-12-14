package dev.sieve.server.monitoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Posts the changes of a monitoring run as JSON to {@code sieve.monitoring.webhook-url}: {@code
 * text} (a line chat tools such as Slack show as is), {@code runId}, {@code cause}, {@code
 * datasetVersion}, {@code screened} and {@code changes}. A run with more than {@value #CHUNK}
 * changes is sent in several posts, each with {@code part} and {@code parts}. Changes on hits the
 * customer is cleared for are left out.
 */
public final class MonitoringWebhook implements Consumer<PortfolioMonitor.Run> {

    private static final Logger log = LoggerFactory.getLogger(MonitoringWebhook.class);
    static final int CHUNK = 500;

    private final URI url;
    private final ObjectMapper json;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * Creates the webhook.
     *
     * @param url where to post
     * @param json writes the body
     */
    public MonitoringWebhook(URI url, ObjectMapper json) {
        this.url = url;
        this.json = json;
    }

    @Override
    public void accept(PortfolioMonitor.Run run) {
        List<MonitoringEvent> changes = run.changes().stream().filter(e -> !e.cleared()).toList();
        int parts = (changes.size() + CHUNK - 1) / CHUNK;
        for (int part = 0; part < parts; part++) {
            List<MonitoringEvent> chunk =
                    changes.subList(part * CHUNK, Math.min(changes.size(), (part + 1) * CHUNK));
            post(body(run, changes, chunk, part + 1, parts));
        }
    }

    static Map<String, Object> body(
            PortfolioMonitor.Run run,
            List<MonitoringEvent> changes,
            List<MonitoringEvent> chunk,
            int part,
            int parts) {
        long customers = changes.stream().map(MonitoringEvent::reference).distinct().count();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(
                "text",
                "Sieve monitoring: "
                        + changes.size()
                        + (changes.size() == 1 ? " change" : " changes")
                        + " for "
                        + customers
                        + (customers == 1 ? " customer" : " customers")
                        + (run.datasetVersion() == null ? "" : " at " + run.datasetVersion()));
        body.put("runId", run.runId().toString());
        body.put("cause", run.cause());
        body.put("datasetVersion", run.datasetVersion());
        body.put("screened", run.screened());
        if (parts > 1) {
            body.put("part", part);
            body.put("parts", parts);
        }
        body.put("changes", chunk);
        return body;
    }

    private void post(Map<String, Object> body) {
        try {
            HttpRequest request =
                    HttpRequest.newBuilder(url)
                            .timeout(Duration.ofSeconds(20))
                            .header("Content-Type", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json.writeValueAsString(body)))
                            .build();
            HttpResponse<Void> response =
                    http.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 300) {
                log.warn(
                        "Monitoring webhook refused [host={}, status={}]",
                        url.getHost(),
                        response.statusCode());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Monitoring webhook failed [host={}]", url.getHost(), e);
        }
    }
}
