package dev.sieve.ingest.usfda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsFdaDisqualifiedInvestigatorsProviderTest {

    private static final UsFdaDisqualifiedInvestigatorsProvider PROVIDER =
            new UsFdaDisqualifiedInvestigatorsProvider(
                    URI.create("http://localhost/sdExportData.cfm"), HttpClient.newHttpClient());

    // The header and twelve rows of the real FDA export (read 2026-12-19), two of them with
    // restrictions removed.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsFdaDisqualifiedInvestigatorsProviderTest.class.getResourceAsStream(
                        "/us_fda_restricted_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadListedInvestigatorsAndSkipRemovedRestrictions() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "William A. Abruzzi Jr.",
                        "Allan R. Allbritton",
                        "Michael A. Arata",
                        "Bernard A. Corbett III",
                        "Louis F. Fabre",
                        "Maria Anne Kirkman Campbell",
                        "Christopher M. Phillips",
                        "Roger C. Poisson",
                        "Todd V. Swanson",
                        "William H. Ziering");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("us-fda-ci-"));
        assertThat(all)
                .allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL));
    }

    @Test
    void shouldMapInvestigatorWhenDisqualified() throws Exception {
        SanctionedEntity e = sample().get(9);
        assertThat(e.listSource()).isEqualTo(ListSource.US_FDA_DISQUALIFIED_INVESTIGATORS);
        assertThat(e.primaryName().givenName()).isEqualTo("William H.");
        assertThat(e.primaryName().familyName()).isEqualTo("Ziering");
        assertThat(e.addresses()).extracting(Address::fullAddress).containsExactly("Fresno, CA");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2008-05-20T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Disqualified clinical investigator (FDA CDER), status since 2008-05-20");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldKeepRestrictedStatusAndForeignAddress() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(8).remarks()).startsWith("Restricted clinical investigator (FDA CDRH)");
        assertThat(all.get(7).addresses()).extracting(Address::country).containsExactly("CA");
        assertThat(all.get(5).addresses()).extracting(Address::fullAddress).containsExactly("AL");
    }

    @Test
    void shouldDropCredentialsWhenTheyAreWrittenInsideTheName() {
        NameInfo arata = UsFdaDisqualifiedInvestigatorsProvider.person("Arata, MD, Michael A.");
        assertThat(arata.fullName()).isEqualTo("Michael A. Arata");
        NameInfo razzaque = UsFdaDisqualifiedInvestigatorsProvider.person("Razzaque, Naveed M.D.");
        assertThat(razzaque.fullName()).isEqualTo("Naveed Razzaque");
        NameInfo abruzzi =
                UsFdaDisqualifiedInvestigatorsProvider.person("Abruzzi, Jr., William A., MD");
        assertThat(abruzzi.title()).isEqualTo("Jr.");
        assertThat(abruzzi.familyName()).isEqualTo("Abruzzi");
    }

    @Test
    void shouldFailWhenExportHasNoTable() {
        byte[] page = "<html><body>Error</body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(page))
                .isInstanceOf(ListIngestionException.class);
    }
}
