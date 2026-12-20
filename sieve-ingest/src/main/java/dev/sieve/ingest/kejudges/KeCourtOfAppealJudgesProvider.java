package dev.sieve.ingest.kejudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the judges of Kenya's Court of Appeal from the Judiciary's page of Court of Appeal
 * judges, as politically exposed persons.
 *
 * <p>The page has the same layout as the High Court's: one card per judge with a photo, the name as
 * styled ("Hon. Lady Justice ...", "Hon. Mr. Justice ...") and the designation ("Judge, Court of
 * Appeal", "President-Elect, Court of Appeal"). The style and post-nominal honours are left out of
 * the name and kept in the remarks; "Lady Justice" and "Mr. Justice" give the gender. Ids are
 * {@code ke-caj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://judiciary.go.ke/court-of-appeal-judges/">The Judiciary of Kenya: Court of
 *     Appeal judges</a>
 */
public final class KeCourtOfAppealJudgesProvider extends KeCourtJudgesProvider {

    private static final String DEFAULT_URL = "https://judiciary.go.ke/court-of-appeal-judges/";
    static final Court COURT =
            new Court(
                    ListSource.KE_COURT_OF_APPEAL_JUDGES,
                    "ke-caj-",
                    "KE-COURT-OF-APPEAL",
                    "Judge of the Court of Appeal of Kenya",
                    "Judge, Court of Appeal",
                    " of Kenya",
                    "Court of Appeal");

    /** Creates a provider that reads the Judiciary's page of Court of Appeal judges. */
    public KeCourtOfAppealJudgesProvider() {
        super(COURT, URI.create(DEFAULT_URL));
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of Court of Appeal judges
     * @param httpClient the HTTP client to use
     */
    public KeCourtOfAppealJudgesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of Court of Appeal judges.
     *
     * @param html the page
     * @return one entity per judge card, each once
     * @throws ListIngestionException if the page has no judge cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
