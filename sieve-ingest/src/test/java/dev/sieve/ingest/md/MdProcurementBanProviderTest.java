package dev.sieve.ingest.md;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class MdProcurementBanProviderTest {

    // Seven of the 21 rows of the real ban list table (read 2026-12-20).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MdProcurementBanProviderTest.class.getResourceAsStream(
                        "/md_procurement_ban_sample.html")) {
            return MdProcurementBanProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryRowWhenThePageHasTheTable() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "SRL\"Viz-Stram\"",
                        "SRL \"METNOX\"",
                        "SRL \"Nova Nivel Grup\"",
                        "SRL\"Clean&Clean\"",
                        "SRL\"Pontem-X\"",
                        "SRL\"Crowe Audit FPA\"",
                        "SRL\"Universcons\"");
        assertThat(sample())
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.listSource()).isEqualTo(ListSource.MD_PROCUREMENT_BAN);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                        });
    }

    @Test
    void shouldMapTheRowWhenEveryColumnIsFilled() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Viz-Stram");
        assertThat(e.addresses().get(0).fullAddress()).isEqualTo("sat. Căinari Vechi, r. Soroca");
        assertThat(e.addresses().get(0).country()).isEqualTo("MD");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-10-02T00:00:00Z"));
        assertThat(e.listingReasons())
                .containsExactly(
                        "prezentarea documentelor false în cadrul procedurilor de achiziții publice");
        assertThat(e.remarks())
                .contains("Decision of the Agency: 11/26 din 02.10.2026")
                .contains("Requested by: Inspectoratul General pentru Situații de Urgență")
                .contains("VIZITIU IURIE (50.0%), STRAMALOVSCHII IULIAN (50.0%)")
                .contains("Listed until 2029-10-02");
    }

    @Test
    void shouldKeepTheRemarkWhenACourtSuspendedTheDecision() throws Exception {
        assertThat(sample().get(2).remarks())
                .contains("Remarks: Conform Încheierii Judecătoriei Chișinău din 12.06.2026");
        assertThat(sample().get(2).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Nova Nivel Grup");
    }

    @Test
    void shouldDecodeEntitiesWhenTheNameHasAnAmpersand() throws Exception {
        assertThat(sample().get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Clean&Clean");
    }

    @Test
    void shouldFailWhenThePageHasNoRows() {
        assertThatThrownBy(() -> MdProcurementBanProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
