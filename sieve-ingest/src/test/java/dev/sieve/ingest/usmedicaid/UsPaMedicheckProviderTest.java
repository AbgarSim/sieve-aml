package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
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

class UsPaMedicheckProviderTest {

    private static final UsPaMedicheckProvider PROVIDER =
            new UsPaMedicheckProvider(
                    URI.create("http://localhost/medchk.csv"), HttpClient.newHttpClient());

    // Ten rows of the real Medicheck CSV (read 2026-12-19).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsPaMedicheckProviderTest.class.getResourceAsStream(
                        "/us_pa_medicheck_sample.csv")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Alpha Beta Medical Supply",
                        "Jacqueline A Ingram",
                        "Earl J Kempton",
                        "Jogendra S Chhabra",
                        "Safe Harbor Wellness Center",
                        "Helen M Evrard",
                        "Betta Shmaevich",
                        "Jingmiao Yang",
                        "Andrea M. Krajci",
                        "Albert S Forcella Jr");
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = named("Jacqueline A Ingram");
        assertThat(e.id()).startsWith("us-pa-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_PA_MEDICHECK);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Jacqueline");
        assertThat(e.primaryName().familyName()).isEqualTo("Ingram");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2015-12-02T00:00:00Z"));
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(i -> assertThat(i.value()).isEqualTo("1215178785"));
        assertThat(e.remarks())
                .contains("Precluded from 2015-12-02 to 2020-12-02")
                .contains("Licence or role: Owner")
                .contains("Business: Beaver Dental Associates, LLC");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldMapBusiness() throws Exception {
        SanctionedEntity e = named("Safe Harbor Wellness Center");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.identifiers())
                .extracting(i -> i.type())
                .containsExactly(IdentifierType.OTHER, IdentifierType.TAX_ID);
        assertThat(e.remarks()).isEqualTo("Precluded from 2016-08-03");
    }

    @Test
    void shouldTurnAlternativeNameRound() throws Exception {
        assertThat(named("Earl J Kempton").aliases())
                .singleElement()
                .satisfies(a -> assertThat(a.fullName()).isEqualTo("James Earl Kempton"));
        assertThat(named("Jogendra S Chhabra").identifiers())
                .extracting(i -> i.value())
                .containsExactly("1043343569", "NY2093211");
    }

    @Test
    void shouldLeaveOutReinstatedProviders() throws Exception {
        String csv =
                "\"ProviderName\",\"LicenseNumber\",\"Status\",\"BeginDate\",\"EndDate\",\"CAO\","
                        + "\"NAM_LAST_PROVR\",\"NAM_FIRST_PROVR\"\n"
                        + "\"Doe, Jane\",,\"Reinstated\",01/02/2010 0:00:00,,,\"Doe\",\"Jane\"\n"
                        + "\"Roe, Richard\",,\"Precluded\",01/02/2011 0:00:00,,,\"Roe\",\"Richard\"\n";
        assertThat(PROVIDER.parseResponse(csv.getBytes(StandardCharsets.UTF_8)))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Richard Roe");
    }

    @Test
    void shouldFailOnEmptyFile() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "\"ProviderName\"\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
