package dev.sieve.ingest.kejudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the judges of the High Court of Kenya from the Judiciary's page of High Court judges, as
 * politically exposed persons.
 *
 * <p>The page has one card per judge with a photo, the name as styled ("Hon. Lady Justice Dorah
 * Chepkwony", "Hon. Mr. Justice Kanyi Kimondo", "Hon. Justice (Dr) Joseph K. Sergon") and the
 * designation ("Judge, High Court", "Principal Judge, High Court"). The style, academic titles and
 * post-nominal honours (EBS, OGW, SC) are left out of the name and kept in the remarks; "Lady
 * Justice" and "Mr. Justice" give the gender. The biographies on the cards are not read. Ids are
 * {@code ke-hcj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does
 * not publish these records.
 *
 * @see <a href="https://judiciary.go.ke/high-court-judges/">The Judiciary of Kenya: High Court
 *     judges</a>
 */
public final class KeHighCourtJudgesProvider extends KeCourtJudgesProvider {

    private static final String DEFAULT_URL = "https://judiciary.go.ke/high-court-judges/";
    static final Court COURT =
            new Court(
                    ListSource.KE_HIGH_COURT_JUDGES,
                    "ke-hcj-",
                    "KE-HIGH-COURT",
                    "Judge of the High Court of Kenya",
                    "Judge, High Court",
                    " of Kenya",
                    "High Court");

    /** Creates a provider that reads the Judiciary's page of High Court judges. */
    public KeHighCourtJudgesProvider() {
        super(COURT, URI.create(DEFAULT_URL));
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of High Court judges
     * @param httpClient the HTTP client to use
     */
    public KeHighCourtJudgesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of High Court judges.
     *
     * @param html the page
     * @return one entity per judge card, each once
     * @throws ListIngestionException if the page has no judge cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
