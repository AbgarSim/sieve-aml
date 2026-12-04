package dev.sieve.ingest;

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
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AbstractListProviderTest {

    private final HttpClient client = mock(HttpClient.class);

    @Test
    void shouldRetryWhenDownloadIsCutShort() throws Exception {
        HttpResponse<byte[]> ok = response(200);
        doThrow(new IOException("chunked transfer encoding, state: READING_LENGTH"))
                .doReturn(ok)
                .when(client)
                .send(any(HttpRequest.class), any());

        List<SanctionedEntity> entities = new StubProvider(client).fetch();

        assertThat(entities).isEmpty();
        verify(client, times(2)).send(any(HttpRequest.class), any());
    }

    @Test
    void shouldGiveUpAfterMaxAttemptsWhenNetworkKeepsFailing() throws Exception {
        when(client.send(any(HttpRequest.class), any())).thenThrow(new IOException("reset"));

        assertThatThrownBy(() -> new StubProvider(client).fetch())
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("Network error");
        verify(client, times(AbstractListProvider.MAX_ATTEMPTS))
                .send(any(HttpRequest.class), any());
    }

    @Test
    void shouldNotRetryWhenServerReturnsErrorStatus() throws Exception {
        HttpResponse<byte[]> notFound = response(404);
        doReturn(notFound).when(client).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> new StubProvider(client).fetch())
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("status=404");
        verify(client, times(1)).send(any(HttpRequest.class), any());
    }

    @Test
    void shouldRetryWhenServerAnswersWithServerError() throws Exception {
        HttpResponse<byte[]> failed = response(500);
        HttpResponse<byte[]> ok = response(200);
        doReturn(failed).doReturn(ok).when(client).send(any(HttpRequest.class), any());

        assertThat(new StubProvider(client).fetch()).isEmpty();
        verify(client, times(2)).send(any(HttpRequest.class), any());
    }

    @Test
    void shouldReportServerErrorAfterMaxAttempts() throws Exception {
        HttpResponse<byte[]> failed = response(503);
        doReturn(failed).when(client).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> new StubProvider(client).fetch())
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("status=503");
        verify(client, times(AbstractListProvider.MAX_ATTEMPTS))
                .send(any(HttpRequest.class), any());
    }

    @Test
    void shouldBuildRequestOnceUnlessProviderAsksToRebuild() throws Exception {
        HttpResponse<byte[]> failed = response(500);
        HttpResponse<byte[]> ok = response(200);
        doReturn(failed).doReturn(ok).when(client).send(any(HttpRequest.class), any());
        StubProvider once = new StubProvider(client);
        once.fetch();
        assertThat(once.builds).isEqualTo(1);

        doReturn(failed).doReturn(ok).when(client).send(any(HttpRequest.class), any());
        StubProvider rebuilding = new StubProvider(client, true);
        rebuilding.fetch();
        assertThat(rebuilding.builds).isEqualTo(2);
    }

    @Test
    void shouldRetryFailedPreliminaryRequestWhenRebuilding() throws Exception {
        doReturn(response(200)).when(client).send(any(HttpRequest.class), any());
        StubProvider provider = new StubProvider(client, true);
        provider.failFirstBuild = true;

        assertThat(provider.fetch()).isEmpty();
        assertThat(provider.builds).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSayTheNetworkIsBlockedWhenCloudflareRefuses() throws Exception {
        HttpResponse<byte[]> refused = mock(HttpResponse.class);
        when(refused.statusCode()).thenReturn(403);
        when(refused.body()).thenReturn(new byte[0]);
        when(refused.headers())
                .thenReturn(
                        HttpHeaders.of(Map.of("server", List.of("cloudflare")), (k, v) -> true));
        doReturn(refused).when(client).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> new StubProvider(client).fetch())
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("status=403")
                .hasMessageContaining("Cloudflare");
    }

    @Test
    void shouldAddNoBlockedNoteWhenRefusalHasNoCloudflareHeader() throws Exception {
        assertThat(AbstractListProvider.blockedNote(response(403))).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(new byte[0]);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (k, v) -> true));
        return response;
    }

    private static final class StubProvider extends AbstractListProvider {

        private final boolean rebuild;
        int builds;
        boolean failFirstBuild;

        StubProvider(HttpClient client) {
            this(client, false);
        }

        StubProvider(HttpClient client, boolean rebuild) {
            super(
                    ListSource.OFAC_SDN,
                    URI.create("https://example.test/list.xml"),
                    "*/*",
                    client,
                    Duration.ofSeconds(5));
            this.rebuild = rebuild;
        }

        @Override
        protected boolean rebuildOnRetry() {
            return rebuild;
        }

        @Override
        protected HttpRequest buildRequest(HttpClient client, HttpRequest.Builder builder)
                throws IOException {
            builds++;
            if (failFirstBuild && builds == 1) {
                throw new IOException("token page timed out");
            }
            return builder.GET().build();
        }

        @Override
        Duration retryBackoff() {
            return Duration.ZERO;
        }

        @Override
        protected List<SanctionedEntity> parseResponse(byte[] body) {
            return List.of();
        }
    }
}
