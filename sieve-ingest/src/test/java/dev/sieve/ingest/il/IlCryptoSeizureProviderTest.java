package dev.sieve.ingest.il;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class IlCryptoSeizureProviderTest {

    private static final byte[] CHALLENGE =
            "<html><head><META NAME=\"robots\" CONTENT=\"noindex,nofollow\"><script src=\"/_Incapsula_Resource?SWJIYLWA=x\"></script></head></html>"
                    .getBytes(StandardCharsets.UTF_8);

    @Test
    void shouldTellJsonFromAnHtmlPage() {
        assertThat(IlCryptoSeizureProvider.isJson("  {\"items\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isTrue();
        assertThat(IlCryptoSeizureProvider.isJson(CHALLENGE)).isFalse();
        assertThat(IlCryptoSeizureProvider.isJson(new byte[0])).isFalse();
    }

    @Test
    void shouldRetryWhenTheBotCheckAnswersOnce() throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> challenge = response(CHALLENGE);
        HttpResponse<byte[]> wallets = response(read("il_crypto_wallets_sample.json"));
        HttpResponse<byte[]> operatives = response(read("il_crypto_operatives_sample.json"));
        HttpResponse<byte[]> organisations = response(read("il_crypto_organisations_sample.json"));
        doReturn(challenge)
                .doReturn(wallets)
                .doReturn(operatives)
                .doReturn(organisations)
                .when(client)
                .send(any(HttpRequest.class), any());

        IlCryptoSeizureProvider provider =
                new IlCryptoSeizureProvider(URI.create("https://example.test/api/"), client);

        assertThat(provider.fetch()).hasSize(7);
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        return response;
    }

    private static byte[] read(String name) throws IOException {
        try (InputStream in = IlCryptoSeizureProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }
}
