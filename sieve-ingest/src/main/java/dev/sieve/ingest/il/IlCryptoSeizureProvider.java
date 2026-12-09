package dev.sieve.ingest.il;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.HttpClientFactory;
import dev.sieve.ingest.ListMetadata;
import dev.sieve.ingest.ListProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fetches the cryptocurrency wallets Israel has ordered seized, as published by the National Bureau
 * for Counter Terror Financing (NBCTF), and the designated people and organisations each order
 * names as the wallet's holder.
 *
 * <p>The NBCTF site publishes its records through a public content API. Three requests are made:
 * the wallets (required) and the operative and organisation records (to add dates of birth and
 * identity documents to the holders; if either fails, holders keep the name the wallet record
 * gives). {@link IlCryptoSeizureParser} turns them into wallet and holder records.
 *
 * @see <a href="https://nbctf.mod.gov.il/en/sanctions/">NBCTF sanctions</a>
 */
public final class IlCryptoSeizureProvider implements ListProvider {

    private static final Logger log = LoggerFactory.getLogger(IlCryptoSeizureProvider.class);

    /** The NBCTF content API. */
    public static final String DEFAULT_API = "https://nbctf.mod.gov.il/umbraco/delivery/api/v2/";

    static final String WALLETS = "content?filter=contentType:cryptocurrencyWallet&take=10000";
    static final String OPERATIVES = "content?filter=contentType:operative&take=10000";
    static final String ORGANISATIONS = "content?filter=contentType:organization&take=10000";

    private static final int ATTEMPTS = 3;

    private final URI api;
    private final HttpClient client;
    private volatile ListMetadata currentMetadata;

    /** Creates a provider that reads the NBCTF content API. */
    public IlCryptoSeizureProvider() {
        this(
                URI.create(DEFAULT_API),
                HttpClientFactory.createTrustAllClient(Duration.ofSeconds(30)));
    }

    /**
     * Creates a provider with a custom API base and HTTP client (for testing).
     *
     * @param api the API base, ending in a slash
     * @param client the HTTP client
     */
    public IlCryptoSeizureProvider(URI api, HttpClient client) {
        this.api = api;
        this.client = client;
        this.currentMetadata =
                new ListMetadata(
                        ListSource.IL_NBCTF_CRYPTO, null, null, null, api.resolve(WALLETS), 0);
    }

    @Override
    public ListSource source() {
        return ListSource.IL_NBCTF_CRYPTO;
    }

    @Override
    public ListMetadata metadata() {
        return currentMetadata;
    }

    @Override
    public List<SanctionedEntity> fetch() throws ListIngestionException {
        Instant start = Instant.now();
        log.info("Fetching IL NBCTF crypto seizures [api={}]", api);
        try {
            byte[] wallets = get(WALLETS);
            byte[] operatives = optional(OPERATIVES);
            byte[] organisations = optional(ORGANISATIONS);
            List<SanctionedEntity> entities =
                    IlCryptoSeizureParser.parse(wallets, operatives, organisations, Instant.now());
            if (entities.isEmpty()) {
                throw new ListIngestionException(
                        "IL NBCTF crypto API returned no wallets; the API may have changed",
                        ListSource.IL_NBCTF_CRYPTO);
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(wallets);
            currentMetadata =
                    new ListMetadata(
                            ListSource.IL_NBCTF_CRYPTO,
                            Instant.now(),
                            null,
                            HexFormat.of().formatHex(digest.digest()),
                            api.resolve(WALLETS),
                            entities.size());
            log.info(
                    "IL NBCTF crypto seizures ingestion complete [entities={}, duration={}ms]",
                    entities.size(),
                    Duration.between(start, Instant.now()).toMillis());
            return entities;
        } catch (ListIngestionException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ListIngestionException(
                    "IL NBCTF crypto fetch interrupted", ListSource.IL_NBCTF_CRYPTO, e);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 algorithm not available", e);
        } catch (Exception e) {
            throw new ListIngestionException(
                    "Error during IL NBCTF crypto ingestion: " + e.getMessage(),
                    ListSource.IL_NBCTF_CRYPTO,
                    e);
        }
    }

    @Override
    public boolean hasUpdates(ListMetadata previousMetadata) {
        return true;
    }

    private byte[] optional(String path) throws InterruptedException {
        try {
            return get(path);
        } catch (IOException | ListIngestionException e) {
            log.warn(
                    "IL NBCTF holder details unavailable, holders keep their names only [path={},"
                            + " error={}]",
                    path,
                    e.getMessage());
            return null;
        }
    }

    private byte[] get(String path)
            throws IOException, InterruptedException, ListIngestionException {
        URI uri = api.resolve(path);
        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(120))
                        .header("Accept", "application/json")
                        .header("User-Agent", "sieve-aml/1.0")
                        .GET()
                        .build();
        for (int attempt = 1; ; attempt++) {
            try {
                HttpResponse<byte[]> response =
                        client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() == 200) {
                    return response.body();
                }
                if (response.statusCode() < 500 || attempt >= ATTEMPTS) {
                    throw new ListIngestionException(
                            "IL NBCTF crypto fetch failed [status="
                                    + response.statusCode()
                                    + ", uri="
                                    + uri
                                    + "]",
                            ListSource.IL_NBCTF_CRYPTO);
                }
            } catch (IOException e) {
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
            }
            Thread.sleep(2000L * attempt);
        }
    }
}
