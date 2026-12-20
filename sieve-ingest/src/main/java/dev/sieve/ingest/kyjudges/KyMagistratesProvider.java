package dev.sieve.ingest.kyjudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the magistrates of the Summary Court of the Cayman Islands, sitting and former, from the
 * Judicial Administration's page of magistrates, as politically exposed persons.
 *
 * <p>The page has the same layout as the Grand Court's: one card per magistrate with a photo, the
 * name as styled ("Her Hon. Ms. Vanessa Allard", "His Hon. Mr. Duane Murray") and the position
 * ("Magistrate of the Summary Court", "Former Magistrate of the Summary Court"). The style is left
 * out of the name and kept in the remarks; "His Hon." and "Her Hon." give the gender. The site
 * shows the Chief Magistrate on a separate page, which is not read. Ids are {@code ky-mag-} plus
 * the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does not publish these
 * records.
 *
 * @see <a href="https://judicial.ky/magistrates/">Cayman Islands Law Courts: Magistrates of the
 *     Summary Court</a>
 */
public final class KyMagistratesProvider extends KyCourtJudgesProvider {

    static final Court COURT =
            new Court(
                    ListSource.KY_MAGISTRATES,
                    "ky-mag-",
                    "KY-SUMMARY-COURT",
                    "Magistrate of the Summary Court of the Cayman Islands",
                    "Magistrate of the Summary Court",
                    "https://judicial.ky/magistrates/",
                    "Summary Court");

    /** Creates a provider that reads the page of magistrates. */
    public KyMagistratesProvider() {
        super(COURT);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of magistrates
     * @param httpClient the HTTP client to use
     */
    public KyMagistratesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of magistrates.
     *
     * @param html the page
     * @return one entity per card, each once
     * @throws ListIngestionException if the page has no cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
