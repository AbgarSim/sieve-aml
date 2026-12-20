package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsInMedicaidTerminationsProviderTest {

    private static final UsInMedicaidTerminationsProvider PROVIDER =
            new UsInMedicaidTerminationsProvider(
                    URI.create("http://localhost/OMPP_Terminations.xlsx"),
                    HttpClient.newHttpClient());

    // The title, header and eleven rows of the real workbook (read 2026-12-20), copied into a small
    // workbook with the same date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsInMedicaidTerminationsProviderTest.class.getResourceAsStream(
                        "/us_in_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadPeopleAndBusinesses() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Aaron Amos",
                        "Abubakar Durrani",
                        "Accura Medical Laboratory",
                        "Anis G. Chalhoub",
                        "John K Sturman Jr.",
                        "Russell Harms",
                        "Valco Health Care",
                        "Supportive Behavior Solutions, LLC",
                        "CPO PSC",
                        "Kathryn Wilt",
                        "Eddie Kemper");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .filteredOn(e -> e.entityType() == EntityType.ENTITY)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Accura Medical Laboratory",
                        "Valco Health Care",
                        "Supportive Behavior Solutions, LLC",
                        "CPO PSC");
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.id()).startsWith("us-in-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_IN_MEDICAID_TERMINATIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("John K");
        assertThat(e.primaryName().familyName()).isEqualTo("Sturman");
        assertThat(e.primaryName().title()).isEqualTo("Jr.");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1285673848");
        assertThat(e.addresses())
                .extracting(Address::fullAddress)
                .containsExactly("Indianapolis, IN", "Anderson, IN");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2015-08-27T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo("Terminated for cause by Indiana Medicaid (OMPP) from 2015-08-27");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldReadSeveralNpisAndLocations() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(6).identifiers())
                .extracting(Identifier::value)
                .containsExactly("1083780910", "1982612586");
        assertThat(all.get(3).addresses())
                .extracting(Address::city)
                .containsExactly("Corydon", "Louisville", "Hanover", "Charlestown", "New Albany");
        assertThat(all.get(0).identifiers()).isEmpty();
    }

    @Test
    void shouldDropCredentials() {
        assertThat(UsInMedicaidTerminationsProvider.parse("Eddie Kemper M.D.").familyName())
                .isEqualTo("Kemper");
        assertThat(UsInMedicaidTerminationsProvider.parse("Kathryn Wilt N.P.").fullName())
                .isEqualTo("Kathryn Wilt");
        assertThat(UsInMedicaidTerminationsProvider.parse("Heritage Pharmacy").givenName())
                .isNull();
    }

    @Test
    void shouldFailWhenNotAWorkbook() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
