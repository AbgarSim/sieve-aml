package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsDeSanctionedProvidersProviderTest {

    private static final UsDeSanctionedProvidersProvider PROVIDER =
            new UsDeSanctionedProvidersProvider(
                    URI.create("http://localhost/report.pdf"), HttpClient.newHttpClient());

    // The first and last of the 34 pages of the real PDF (read 2026-12-20): 56 rows from the
    // first page, with wrapped comments and numbers, and seven from the last.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsDeSanctionedProvidersProviderTest.class.getResourceAsStream(
                        "/us_de_medicaid_sample.pdf")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRowOfEveryPage() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(63);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).filteredOn(e -> e.entityType() == EntityType.ENTITY).hasSize(5);
        assertThat(all.get(0).primaryName().fullName()).isEqualTo("Atlantic Health Care Inc");
        assertThat(all.get(62).primaryName().fullName()).isEqualTo("Marissa Ann Player");
        assertThat(all)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT));
    }

    @Test
    void shouldMapPersonAndMoveCredentialToRemarks() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.id()).startsWith("us-de-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_DE_SANCTIONED_PROVIDERS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Erik D. Stancofski");
        assertThat(e.primaryName().familyName()).isEqualTo("Stancofski");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1104828094", "C10005265", "BS5314505");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2008-12-02T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Delaware Medicaid sanctioned provider (report year 2008); sanction:"
                                + " Medicaid Sanction; effective 2008-12-02; reinstated date:"
                                + " 3/6/2015; credential or note: MD; taxonomy: 208600000X;"
                                + " comments: Active - Provider was sent a letter of Reprimand -"
                                + " 12/2/2008");
    }

    @Test
    void shouldJoinWrappedCells() throws Exception {
        SanctionedEntity berlin = sample().get(14);
        assertThat(berlin.primaryName().fullName()).isEqualTo("James Berlin");
        assertThat(berlin.identifiers())
                .extracting(Identifier::value)
                .contains("BB1130309 / FB3013454");
    }

    @Test
    void shouldKeepTextWhenEffectiveDateIsMistyped() throws Exception {
        SanctionedEntity baker = sample().get(7);
        assertThat(baker.primaryName().fullName()).isEqualTo("Yvette K. Baker");
        assertThat(baker.listedDate()).isNull();
        assertThat(baker.remarks()).contains("effective 7/20/014");
    }

    @Test
    void shouldReadAkaAndBracketedSurname() throws Exception {
        SanctionedEntity bransfield = sample().get(11);
        assertThat(bransfield.primaryName().fullName()).isEqualTo("Cindy L. Bransfield");
        assertThat(bransfield.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Cindy Robinson");

        UsDeSanctionedProvidersProvider.Name lyle =
                UsDeSanctionedProvidersProvider.name("Amy Rebecca Lyle (Hall) RN");
        assertThat(lyle.primary().fullName()).isEqualTo("Amy Rebecca Lyle");
        assertThat(lyle.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Amy Rebecca Hall");
        assertThat(lyle.aliases()).extracting(NameInfo::nameType).containsOnly(NameType.AKA);
        assertThat(lyle.credentials()).containsExactly("RN");

        UsDeSanctionedProvidersProvider.Name curcio =
                UsDeSanctionedProvidersProvider.name("Jo Ann Curcio, PHD (AKA Jo Ann Cohen)");
        assertThat(curcio.primary().fullName()).isEqualTo("Jo Ann Curcio");
        assertThat(curcio.aliases()).extracting(NameInfo::fullName).containsExactly("Jo Ann Cohen");
    }

    @Test
    void shouldTellRolesFromNamesWhenTheyFollowTheName() {
        UsDeSanctionedProvidersProvider.Name owner =
                UsDeSanctionedProvidersProvider.name("Kelly Renee Gonzales (Owner)");
        assertThat(owner.primary().fullName()).isEqualTo("Kelly Renee Gonzales");
        assertThat(owner.aliases()).isEmpty();
        assertThat(owner.credentials()).containsExactly("Owner");

        UsDeSanctionedProvidersProvider.Name johnson =
                UsDeSanctionedProvidersProvider.name("James Weldon Johnson, JR, RN");
        assertThat(johnson.primary().fullName()).isEqualTo("James Weldon Johnson JR");
        assertThat(johnson.credentials()).containsExactly("RN");

        assertThat(UsDeSanctionedProvidersProvider.name("Nadia Ahmed-DCW").primary().fullName())
                .isEqualTo("Nadia Ahmed");
        assertThat(
                        UsDeSanctionedProvidersProvider.name("Shardaben Patel DBA E-Z Pharmacy")
                                .business())
                .isEqualTo("E-Z Pharmacy");
        assertThat(UsDeSanctionedProvidersProvider.name("R&V Medical Supplies, LLC").person())
                .isFalse();
    }

    @Test
    void shouldFailWhenNotAPdf() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html>Not found</html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("Delaware");
    }
}
