package dev.sieve.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Posts each list alert as JSON to a webhook (Spring {@code sieve.alerts.webhook-url}, Vert.x
 * {@code SIEVE_ALERTS_WEBHOOK_URL}): {@code source}, {@code kind}, {@code message}, {@code
 * previousCount}, {@code fetchedCount}, {@code at}, and a {@code text} line that chat tools such as
 * Slack show as is.
 */
public final class AlertWebhook implements Consumer<IngestionAlert> {

    private static final Logger log = LoggerFactory.getLogger(AlertWebhook.class);

    private final URI url;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();

    /**
     * Creates the webhook.
     *
     * @param url where alerts are posted
     */
    public AlertWebhook(URI url) {
        this.url = url;
    }

    @Override
    public void accept(IngestionAlert alert) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", "Sieve list alert: " + alert.message());
        body.put("source", alert.source().name());
        body.put("kind", alert.kind().name());
        body.put("message", alert.message());
        body.put("previousCount", alert.previousCount());
        body.put("fetchedCount", alert.fetchedCount());
        body.put("at", alert.at().toString());
        try {
            HttpRequest request =
                    HttpRequest.newBuilder(url)
                            .timeout(Duration.ofSeconds(20))
                            .header("Content-Type", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json.writeValueAsString(body)))
                            .build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete(
                            (response, error) -> {
                                if (error != null) {
                                    log.warn(
                                            "Alert webhook failed [host={}]", url.getHost(), error);
                                } else if (response.statusCode() >= 300) {
                                    log.warn(
                                            "Alert webhook refused [host={}, status={}]",
                                            url.getHost(),
                                            response.statusCode());
                                }
                            });
        } catch (Exception e) {
            log.warn("Alert webhook failed [host={}]", url.getHost(), e);
        }
    }
}
