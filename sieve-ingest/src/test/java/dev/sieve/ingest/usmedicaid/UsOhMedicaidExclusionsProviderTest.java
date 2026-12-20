package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsOhMedicaidExclusionsProviderTest {

    private static final UsOhMedicaidExclusionsProvider PROVIDER =
            new UsOhMedicaidExclusionsProvider(
                    URI.create("http://localhost/provider-exclusion-and-suspension-list"),
                    HttpClient.newHttpClient());

    // The workbook of 2026-12-18 as read on 2026-12-20, cut down: its empty first sheet, the header
    // and seven rows of the individuals sheet (one with a text date of birth, one without a
    // status, one blank) and the header and five rows of the organisations sheet, with the dates
    // as date cells.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsOhMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_oh_medicaid_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadBothSheetsWhenWorkbookIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Liban Abdi",
                        "Hayat Abdullahi",
                        "Michelle D Batenburg",
                        "Zakiyyah H Bey",
                        "Jean S Choy-Zannoni",
                        "Erica Buford",
                        "1 Safe Transportation Ambulance Service",
                        "2ndChanceHaven, LLC",
                        "3 Ease Home Health Care",
                        "Camal, LLC",
                        "Enginuit Design, LTD.");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL)).hasSize(6);
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.US_OH_MEDICAID_EXCLUSIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                            assertThat(e.id()).startsWith("us-oh-med-");
                        });
    }

    @Test
    void shouldMapPersonWithBirthDateAndSeveralNumbersWhenListed() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.primaryName().givenName()).isEqualTo("Liban");
        assertThat(e.primaryName().familyName()).isEqualTo("Abdi");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1978, 9, 5));
        assertThat(e.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1447317433", "1598934424", "2744918", "2798898");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2015-04-22T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Ohio Medicaid provider excluded; action date 2015-04-22; provider type: 45"
                                + " - Waivered Services Organization, 60 - Medicare Certified Home"
                                + " Health Agency");
        assertThat(sample().get(4).datesOfBirth()).containsExactly(LocalDate.of(1933, 6, 8));
    }

    @Test
    void shouldTurnBracketedAndAkaSurnamesIntoAliasesWhenListed() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(2).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Michelle D Kamzelski");
        assertThat(all.get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Zakiyyah H Andrews");
        assertThat(all.get(5).remarks())
                .isEqualTo("Ohio Medicaid provider; action date 2026-07-29");
    }

    @Test
    void shouldMapOrganisationWithAddressAndDbaWhenListed() throws Exception {
        List<SanctionedEntity> all = sample();
        SanctionedEntity e = all.get(8);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.addresses().get(0).fullAddress())
                .isEqualTo("766 E. 92nd St., 1st Floor, Cleveland, OH, 44108");
        assertThat(all.get(9).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ST ES Urgent Care");
        assertThat(all.get(10).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Align Home Health");
        assertThat(all.get(6).identifiers())
                .extracting(Identifier::value)
                .containsExactly("2905780");
    }

    @Test
    void shouldFindWorkbookLinkWhenPageLinksIt() {
        String html =
                "<a href=\"https://dam.assets.ohio.gov/raw/upload/v1797614120/medicaid.ohio.gov/Providers/"
                        + "Enrollment%20and%20Support/Enrollment/ExclusionSuspensionList_12_18_2026.xlsx\">list</a>";
        assertThat(UsOhMedicaidExclusionsProvider.listLink(html))
                .endsWith("ExclusionSuspensionList_12_18_2026.xlsx");
        assertThat(UsOhMedicaidExclusionsProvider.listLink("<html></html>")).isNull();
    }

    @Test
    void shouldFailWhenBytesAreNotAWorkbook() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2, 3}))
                .isInstanceOf(ListIngestionException.class);
    }
}
