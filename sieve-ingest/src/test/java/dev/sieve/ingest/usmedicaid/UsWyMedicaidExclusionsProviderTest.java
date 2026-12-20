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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsWyMedicaidExclusionsProviderTest {

    private static final UsWyMedicaidExclusionsProvider PROVIDER =
            new UsWyMedicaidExclusionsProvider(
                    URI.create("http://localhost/medicaid/"), HttpClient.newHttpClient());

    // The first of the six pages of the real PDF (read 2026-12-20): the header and seventeen rows,
    // one of them a second row for the same person with another business.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsWyMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_wy_medicaid_sample.pdf")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryDatedRow() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(16);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all.subList(0, 5))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Kare's Home Health",
                        "Dental Care of Fremont County, LLC",
                        "Jennifer Jean Abrams",
                        "Tanya Forte",
                        "Adebowale Adekale");
        assertThat(all.get(15).primaryName().fullName()).isEqualTo("Craig S Brown");
        assertThat(all).filteredOn(e -> e.entityType() == EntityType.ENTITY).hasSize(2);
    }

    @Test
    void shouldJoinWrappedCells() throws Exception {
        SanctionedEntity barna = sample().get(7);
        assertThat(barna.primaryName().fullName()).isEqualTo("Bethany Jeanette Barna");
        assertThat(barna.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bethany Jeanette Casey", "Bethany Jeanette Asset");
        assertThat(barna.identifiers())
                .extracting(Identifier::value)
                .containsExactly(
                        "RN 38725 (WY) RN 095006519 (OR) RN 101606 (AZ) RN 129418 (MT) RN 96206"
                                + " (TN) RN 00170142 (WA)");
        assertThat(barna.addresses().get(0).fullAddress()).isEqualTo("Thermopolis, WY");
    }

    @Test
    void shouldMapPersonAndMergeRepeatedRow() throws Exception {
        SanctionedEntity e = sample().get(4);
        assertThat(e.id()).startsWith("us-wy-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_WY_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Adebowale");
        assertThat(e.primaryName().familyName()).isEqualTo("Adekale");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Ted Adekale");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("127297700");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2011-08-10T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded by Wyoming Medicaid from 2011-08-10; provider type: Training DD"
                                + " Waiver; business: JY Adekale Global Initiative, Developmental"
                                + " Resource Center (DRC)");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldReadFormerSurnamesAndNpi() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(2).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Jennifer Jean McLagan");
        assertThat(all.get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Tanya Whitehead");
        assertThat(all.get(12).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Wayne Berry");
        assertThat(all.get(15).identifiers())
                .extracting(Identifier::value)
                .containsExactly("1740290253", "1087711 00 WY Prov # NPI 1740290253");
    }

    @Test
    void shouldFindTheExclusionListLink() {
        String html =
                "<a href=\"https://health.wyo.gov/wp-content/uploads/2026/02/SFY-2025-Annual-Report.pdf\">"
                        + "Report</a><a href=\"https://health.wyo.gov/wp-content/uploads/2026/12/"
                        + "2026_12_01_-Wyoming-Medicaid-Exclusion-List.pdf\">List</a>";
        assertThat(UsWyMedicaidExclusionsProvider.listLink(html))
                .isEqualTo(
                        "https://health.wyo.gov/wp-content/uploads/2026/12/"
                                + "2026_12_01_-Wyoming-Medicaid-Exclusion-List.pdf");
        assertThat(UsWyMedicaidExclusionsProvider.listLink("<p>nothing</p>")).isNull();
    }

    @Test
    void shouldFailWhenNotAPdf() {
        assertThatThrownBy(
                        () -> PROVIDER.parseResponse("not a pdf".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
