package dev.sieve.ingest.br;

import dev.sieve.core.model.ListSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;

/**
 * Fetches CNEP, Brazil's national register of punished companies (Cadastro Nacional de Empresas
 * Punidas), published daily by the Comptroller General of the Union (CGU) on the Portal da
 * Transparência.
 *
 * <p>CNEP lists companies, and the people behind them, punished under the Clean Company Act (Lei
 * 12.846/2013), for example with fines or leniency agreements. The portal serves it in the same zip
 * and CSV layout as CEIS, so the parsing is shared with {@link BrCeisProvider}. Ids are {@code
 * br-cnep-} followed by the CNPJ or CPF digits.
 *
 * @see <a href="https://portaldatransparencia.gov.br/download-de-dados/cnep">CNEP downloads</a>
 */
public final class BrCnepProvider extends BrCeisProvider {

    /** The portal path that serves a day's file when a date is appended. */
    public static final String CNEP_URL =
            "https://portaldatransparencia.gov.br/download-de-dados/cnep";

    /** Creates a provider that reads the portal. */
    public BrCnepProvider() {
        super(ListSource.BR_CNEP, URI.create(CNEP_URL));
    }

    /**
     * Creates a provider with a custom base URI, HTTP client and clock (for testing).
     *
     * @param baseUri the path a date is appended to
     * @param httpClient the HTTP client to use for requests
     * @param clock the clock that gives today's date
     */
    public BrCnepProvider(URI baseUri, HttpClient httpClient, Clock clock) {
        super(ListSource.BR_CNEP, baseUri, httpClient, clock);
    }
}
