package dev.sieve.ingest.kyjudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the judges of the Court of Appeal of the Cayman Islands, sitting and former, from the
 * Judicial Administration's page of Court of Appeal judges, as politically exposed persons.
 *
 * <p>The page has the same layout as the Grand Court's: one card per judge with a photo, the name
 * as styled ("Hon. Justice John Martin KC", "Rt. Hon. Sir Bernard Rix KC") and the position ("Judge
 * of the Court of Appeal", "Former Judge of the Court of Appeal", "Former Chief Justice, Judge of
 * the Court of Appeal"). The style and post-nominals are left out of the name and kept in the
 * remarks. Ids are {@code ky-caj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the
 * public site does not publish these records.
 *
 * @see <a href="https://judicial.ky/court-of-appeal-judges/">Cayman Islands Law Courts: Judges of
 *     Appeal</a>
 */
public final class KyCourtOfAppealJudgesProvider extends KyCourtJudgesProvider {

    static final Court COURT =
            new Court(
                    ListSource.KY_COURT_OF_APPEAL_JUDGES,
                    "ky-caj-",
                    "KY-COURT-OF-APPEAL",
                    "Judge of the Court of Appeal of the Cayman Islands",
                    "Judge of the Court of Appeal",
                    "https://judicial.ky/court-of-appeal-judges/",
                    "Court of Appeal");

    /** Creates a provider that reads the page of Court of Appeal judges. */
    public KyCourtOfAppealJudgesProvider() {
        super(COURT);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of Court of Appeal judges
     * @param httpClient the HTTP client to use
     */
    public KyCourtOfAppealJudgesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of Court of Appeal judges.
     *
     * @param html the page
     * @return one entity per card, each once
     * @throws ListIngestionException if the page has no cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
