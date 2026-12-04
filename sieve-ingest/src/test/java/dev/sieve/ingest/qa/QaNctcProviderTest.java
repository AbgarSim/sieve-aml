package dev.sieve.ingest.qa;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class QaNctcProviderTest {

    @Test
    void shouldNameTheFirewallWhenThePortalRejectsTheRequest() {
        byte[] rejected =
                ("<html><head><title>Request Rejected</title></head><body>The requested URL was"
                                + " rejected. Please consult with your administrator.</body></html>")
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new QaNctcProvider().parseResponse(rejected))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("firewall");
    }
}
