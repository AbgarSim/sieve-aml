package dev.sieve.ingest.kyjudges;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;

/**
 * Fetches the judges of the Grand Court of the Cayman Islands, sitting and former, from the
 * Judicial Administration's page of Grand Court judges, as politically exposed persons.
 *
 * <p>The page has one card per judge with a photo, the name as styled ("Hon. Justice Richard
 * Williams", "Hon. Nigel Clifford KC") and the position: "Judge of the Grand Court" for the sitting
 * judges and, in a folded section below them, "Former Judge of the Grand Court". The style ("Hon.",
 * "Justice") and post-nominals (KC, QC, CBE, OBE, MBE) are left out of the name; a name with a
 * familiar form in brackets ("Robert (Robin) McMillan") gets that form as an alias. Ids are {@code
 * ky-gcj-} plus the card's post id. Tagged {@link RiskTopic#PEP}, so the public site does not
 * publish these records.
 *
 * @see <a href="https://judicial.ky/grand-court-judges/">Cayman Islands Law Courts: Judges of the
 *     Grand Court</a>
 */
public final class KyGrandCourtJudgesProvider extends KyCourtJudgesProvider {

    static final Court COURT =
            new Court(
                    ListSource.KY_GRAND_COURT_JUDGES,
                    "ky-gcj-",
                    "KY-GRAND-COURT",
                    "Judge of the Grand Court of the Cayman Islands",
                    "Judge of the Grand Court",
                    "https://judicial.ky/grand-court-judges/",
                    "Grand Court");

    /** Creates a provider that reads the page of Grand Court judges. */
    public KyGrandCourtJudgesProvider() {
        super(COURT);
    }

    /**
     * Creates a provider with a custom URI and HTTP client (for testing).
     *
     * @param uri the page of Grand Court judges
     * @param httpClient the HTTP client to use
     */
    public KyGrandCourtJudgesProvider(URI uri, HttpClient httpClient) {
        super(COURT, uri, httpClient);
    }

    /**
     * Builds the entities from the page of Grand Court judges.
     *
     * @param html the page
     * @return one entity per card, each once
     * @throws ListIngestionException if the page has no cards
     */
    static List<SanctionedEntity> parse(String html) throws ListIngestionException {
        return parse(html, COURT);
    }
}
