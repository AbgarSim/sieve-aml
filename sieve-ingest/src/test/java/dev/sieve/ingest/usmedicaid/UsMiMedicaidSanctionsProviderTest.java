package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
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

class UsMiMedicaidSanctionsProviderTest {

    private static final UsMiMedicaidSanctionsProvider PROVIDER =
            new UsMiMedicaidSanctionsProvider(
                    URI.create("http://localhost/list.xlsx"), HttpClient.newHttpClient());

    // Fifteen rows of the real workbook (read 2026-12-19, dated December 15, 2026), rewritten as a
    // small workbook with the same cell types; the contact address in the title cell is left out.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsMiMedicaidSanctionsProviderTest.class.getResourceAsStream(
                        "/us_mi_medicaid_sanctions_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(String name, String city) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .filter(e -> e.addresses().stream().anyMatch(a -> city.equals(a.city())))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldMakeRecordsForFirmsAndPeopleWhenParsingSample() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(17);
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(11);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("us-mi-med-");
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_MI_MEDICAID_SANCTIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                        });
    }

    @Test
    void shouldMapPersonWhenRowNamesNoFirm() throws Exception {
        SanctionedEntity e = named("Larry K Aagesen", "Bad Axe");
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Larry K");
        assertThat(e.primaryName().familyName()).isEqualTo("Aagesen");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1063572667", "2901009390");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2013-07-13T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Provider category: Dentist")
                .contains("Sanction 2013-07-13 by MI-Licensing and Regulatory Affairs")
                .contains("Reason: Suspended");
    }

    @Test
    void shouldMapFirmWithBothSanctionDatesWhenRowNamesOnlyFirm() throws Exception {
        SanctionedEntity e = named("1st Priority Physical Therapy LLC", "Detroit");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1134422363");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2016-08-02T00:00:00Z"));
        assertThat(e.remarks())
                .contains("Sanction 2016-08-02 by MDHHS-OIG")
                .contains("Sanction 2024-06-12 by MDHHS-OIG")
                .contains("Reason: Summary Suspension Terminated");
    }

    @Test
    void shouldMergePersonListedWithSeveralFirmsInSameCity() throws Exception {
        SanctionedEntity person = named("Adekunle Oshiyoye", "Farmington Hills");
        assertThat(person.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(person.identifiers()).isEmpty();
        assertThat(person.remarks())
                .contains(
                        "Listed with entity: Advance Visiting Physicians; Alfred Associates"
                                + " Incorporated");
        SanctionedEntity firm = named("Alfred Associates Incorporated", "Farmington Hills");
        assertThat(firm.identifiers()).extracting(Identifier::value).containsExactly("1437721461");
        assertThat(firm.remarks()).contains("Listed with person: Adekunle Oshiyoye");
    }

    @Test
    void shouldKeepPersonsApartWhenSameNameIsInAnotherCity() throws Exception {
        assertThat(sample().stream().filter(e -> e.primaryName().fullName().equals("Anwar Baker")))
                .hasSize(2);
    }

    @Test
    void shouldReadTypedDatesAndKeepUnreadableOnesAsPublished() throws Exception {
        SanctionedEntity bashir = named("Javaid M Bashir", "Jackson");
        assertThat(bashir.listedDate()).isEqualTo(Instant.parse("2013-07-03T00:00:00Z"));
        assertThat(bashir.remarks())
                .contains("Sanction 2013-07-03 by DCH-OIG")
                .contains("2014-12-08, 0219/2015 (as published), 2015-06-04, 2015-04-10");

        SanctionedEntity beaudrie = named("Joshua Beaudrie", "Flint");
        assertThat(beaudrie.listedDate()).isNull();
        assertThat(beaudrie.remarks()).contains("Sanction 05817/2023 (as published) by MDHHS");

        SanctionedEntity cooper = named("Marcellus M Cooper", "Clinton Township");
        assertThat(cooper.listedDate()).isNull();
        assertThat(cooper.remarks()).isEqualTo("Provider category: Home Help");
    }

    @Test
    void shouldReadNumberStoredAsTextWhenNpiCellIsText() throws Exception {
        SanctionedEntity e = named("Anmy Tran", "Clinton Township");
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1184654188", "5901001910");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2011-09-26T00:00:00Z"));
    }

    @Test
    void shouldThrowWhenHeaderRowIsMissing() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "not a workbook".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
