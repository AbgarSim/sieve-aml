package dev.sieve.ingest.za;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ZaFicProviderTest {

    private static final String XML =
            """
            <?xml version="1.0" standalone="yes"?>
            <NewDataSet>
              <Table>
                <IndividualID>1</IndividualID>
                <ReferenceNumber>KPi.033</ReferenceNumber>
                <FullName> RI  WON HO  </FullName>
                <ListedOn>2016-11-30</ListedOn>
              </Table>
            </NewDataSet>
            """;

    private final HttpClient client = mock(HttpClient.class);

    private ZaFicProvider provider() {
        return new ZaFicProvider(URI.create("https://example.test/za"), client, Duration.ZERO);
    }

    @Test
    void shouldRetryWhenServerFailsOnce() throws Exception {
        HttpResponse<byte[]> failed = response(500, "");
        HttpResponse<byte[]> ok = response(200, XML);
        doReturn(failed).doReturn(ok).when(client).send(any(HttpRequest.class), any());

        assertThat(provider().fetch()).isNotEmpty();
        verify(client, times(2)).send(any(HttpRequest.class), any());
    }

    @Test
    void shouldRetryWhenRequestTimesOut() throws Exception {
        HttpResponse<byte[]> ok = response(200, XML);
        doThrow(new HttpTimeoutException("request timed out"))
                .doReturn(ok)
                .when(client)
                .send(any(HttpRequest.class), any());

        assertThat(provider().fetch()).isNotEmpty();
    }

    @Test
    void shouldFailAfterThreeServerErrors() throws Exception {
        HttpResponse<byte[]> failed = response(500, "");
        doReturn(failed).when(client).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> provider().fetch())
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("status=500");
        verify(client, times(3)).send(any(HttpRequest.class), any());
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status, String body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        return response;
    }
}
