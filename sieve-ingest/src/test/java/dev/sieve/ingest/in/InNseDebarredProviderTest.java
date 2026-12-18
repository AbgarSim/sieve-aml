package dev.sieve.ingest.in;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class InNseDebarredProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = InNseDebarredProviderTest.class.getResourceAsStream("/in/" + name)) {
            return in.readAllBytes();
        }
    }

    // Nine rows of the real SEBI workbook and five of the other authorities' workbook (read
    // 2026-12-18): revoked rows, an ended fixed period and one person under two orders.
    private static List<SanctionedEntity> sample() throws Exception {
        return InNseDebarredProvider.parse(
                resource("nse_sebi_sample.xlsx"), resource("nse_others_sample.xlsx"), TODAY);
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldKeepOnlyDebarmentsInForce() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Faraaz Irfan Chapra",
                        "Sandeep Jamnadas Merchant",
                        "Fotoset Trading Private Limited",
                        "Toshan Seeds Private Limited",
                        "Sachindra Nath Bhattacharya",
                        "Citrus Check Inns Limited",
                        "PERUMAL KANNAN",
                        "SASIKALA ARJUNAN",
                        "Vijaykumar",
                        "Pranav Jewellers");
        assertThat(sample()).allSatisfy(e -> assertThat(e.id()).startsWith("in-nse-"));
    }

    @Test
    void shouldMapPerson() throws Exception {
        SanctionedEntity e = named("Faraaz Irfan Chapra");
        assertThat(e.listSource()).isEqualTo(ListSource.IN_NSE_DEBARRED);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.TAX_ID, "BEEPC7011J"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-12-07T00:00:00Z"));
        assertThat(e.remarks()).contains("Spice Islands Industries").contains("NSE/INVG/77813");
        assertThat(e.programs()).extracting(SanctionsProgram::code).containsExactly("IN-NSE-SEBI");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldTypeByPanOrName() throws Exception {
        assertThat(named("Fotoset Trading Private Limited").entityType())
                .isEqualTo(EntityType.ENTITY);
        assertThat(named("Pranav Jewellers").entityType()).isEqualTo(EntityType.ENTITY);
        SanctionedEntity citrus = named("Citrus Check Inns Limited");
        assertThat(citrus.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(citrus.identifiers())
                .extracting(Identifier::value)
                .containsExactly("U55101MH2011PLC222394");
    }

    @Test
    void shouldMergeOrdersOfOnePan() throws Exception {
        SanctionedEntity e = named("Sachindra Nath Bhattacharya");
        assertThat(e.remarks().lines()).hasSize(2);
        assertThat(e.aliases()).isEmpty();
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2016-07-07T00:00:00Z"));
    }

    @Test
    void shouldComputePeriodEnds() {
        LocalDate from = LocalDate.of(2021, 12, 13);
        assertThat(InNseDebarredProvider.end("48", from)).isEqualTo(LocalDate.of(2025, 12, 13));
        assertThat(InNseDebarredProvider.end("5 YEARS 6 MONTHS", from))
                .isEqualTo(LocalDate.of(2027, 6, 13));
        assertThat(InNseDebarredProvider.end("DEBARRED TILL 28-DEC-2021", from))
                .isEqualTo(LocalDate.of(2021, 12, 28));
        assertThat(InNseDebarredProvider.end("DEBARRED TILL 30-10-2023", from))
                .isEqualTo(LocalDate.of(2023, 10, 30));
        assertThat(InNseDebarredProvider.end("TILL FURTHER ORDERS", from)).isNull();
    }
}
