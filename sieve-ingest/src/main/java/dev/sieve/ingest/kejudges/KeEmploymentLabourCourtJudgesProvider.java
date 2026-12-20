package dev.sieve.ingest.kejudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the judges of Kenya's Employment and Labour Relations Court from the Judiciary's page of
 * Employment and Labour Relations Court judges, as politically exposed persons.
 *
 * <p>The page has the same layout as the High Court's: one card per judge with a photo, the name as
 * styled ("Hon. Lady Justice ...", "Hon. Mr. Justice ...") and the designation ("Judge of the
 * ELRC", "Principal Judge, ELRC"; ELRC stands for the Employment and Labour Relations Court). The
 * style and post-nominal honours are left out of the name and kept in the remarks; "Lady Justice"
 * and "Mr. Justice" give the gender. Ids are {@code ke-elrcj-} plus the card's post id. Tagged
 * {@link RiskTopic#PEP}, so the public site does not publish these records.
 *
 * @see <a href="https://judiciary.go.ke/employment-and-labour-relations-court-judges/">The
 *     Judiciary of Kenya: Employment and Labour Relations Court judges</a>
 */
public final class KeEmploymentLabourCourtJudgesProvider extends KeCourtJudgesProvider {

    private static final String DEFAULT_URL =
            "https://judiciary.go.ke/employment-and-labour-relations-court-judges/";
    static final Court COURT =
            new Court(
                    ListSource.KE_EMPLOYMENT_LABOUR_COURT_JUDGES,
                    "ke-elrcj-",
                    "KE-EMPLOYMENT-LABOUR-COURT",
                    "Judge of the Employment and Labour Relations Court of Kenya",
                    "Judge of the ELRC",
                    " (Employment and Labour Relations Court of Kenya)",
                    "Employment and Labour Relations Court");

    /**
     * Creates a provider that reads the Judiciary's page of Employment and Labour Relations Court
     * judges.
     */
    public KeEmploymentLabourCourtJudgesProvider() {
        super(COURT, URI.create(DEFAULT_URL));
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of Employment and Labour Relations Court judges
     * @param httpClient the HTTP client to use
     */
    public KeEmploymentLabourCourtJudgesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of Employment and Labour Relations Court judges.
     *
     * @param html the page
     * @return one entity per judge card, each once
     * @throws ListIngestionException if the page has no judge cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
