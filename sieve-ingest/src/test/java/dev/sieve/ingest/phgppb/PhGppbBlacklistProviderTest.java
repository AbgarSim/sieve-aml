package dev.sieve.ingest.phgppb;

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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PhGppbBlacklistProviderTest {

    private static final LocalDate READ_ON = LocalDate.of(2026, 12, 19);

    // Eleven blacklisting orders of the real portal answer (read 2026-12-19).
    private static byte[] sampleBytes() throws Exception {
        try (InputStream in =
                PhGppbBlacklistProviderTest.class.getResourceAsStream(
                        "/ph_gppb_debarred_sample.json")) {
            return in.readAllBytes();
        }
    }

    private static SanctionedEntity byName(List<SanctionedEntity> all, String name) {
        return all.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldMergeOrdersOfOneContractorWhenRegistrationNumberRepeats() throws Exception {
        List<SanctionedEntity> all = PhGppbBlacklistProvider.parse(sampleBytes(), READ_ON);
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "St. Dominic Industries, Inc.",
                        "Accel Prime Technologies, Inc.",
                        "DC-CON Engineering",
                        "UNIFIED UPLAND FARMERS AND ENTREPRENEURS COMMUNITY ORGANIZATION, INC."
                                + " (UFECO)",
                        "FIRMABUILT CONSTRUCTION",
                        "E. LLANA MARKETING & INDUSTRIAL ENTERPRISES",
                        "Macrorain Trading",
                        "WAWAO Builders",
                        "ELITE GENERAL CONTRACTOR AND DEVELOPMENT CORP.");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("ph-gppb-"));
        assertThat(byName(all, "WAWAO Builders").remarks().lines().count()).isEqualTo(3);
    }

    @Test
    void shouldMapContractorWhenOrderIsInForce() throws Exception {
        SanctionedEntity e =
                byName(
                        PhGppbBlacklistProvider.parse(sampleBytes(), READ_ON),
                        "Accel Prime Technologies, Inc.");
        assertThat(e.listSource()).isEqualTo(ListSource.PH_GPPB_BLACKLIST);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("47735");
        assertThat(e.addresses()).extracting(Address::country).containsExactly("PH");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2025-12-23T00:00:00Z"));
        assertThat(e.remarks())
                .startsWith(
                        "One year blacklisting by Department of Budget and Management -"
                                + " Procurement Service from 2025-12-23 to 2026-12-22; project:"
                                + " SUPPLY AND DELIVERY OF MOUSE, OPTICAL")
                .contains("offences: Failure by the contractor to fully and faithfully comply");
        assertThat(e.remarks().lines().count()).isEqualTo(2);
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldCleanRegistrationNumberAndKeepManagingOfficer() throws Exception {
        List<SanctionedEntity> all = PhGppbBlacklistProvider.parse(sampleBytes(), READ_ON);
        assertThat(byName(all, "Macrorain Trading").identifiers())
                .extracting(Identifier::value)
                .containsExactly("201307-75836-320088222");
        assertThat(byName(all, "ELITE GENERAL CONTRACTOR AND DEVELOPMENT CORP.").remarks())
                .endsWith("Managing officer: Maritoni P. Melegrito");
        assertThat(byName(all, "St. Dominic Industries, Inc.").remarks())
                .doesNotContain("Managing officer");
    }

    @Test
    void shouldDropOrdersWhenTheyHaveEnded() throws Exception {
        List<SanctionedEntity> later =
                PhGppbBlacklistProvider.parse(sampleBytes(), LocalDate.of(2026, 12, 23));
        assertThat(later)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("St. Dominic Industries, Inc.", "Accel Prime Technologies, Inc.")
                .contains("ELITE GENERAL CONTRACTOR AND DEVELOPMENT CORP.");
    }

    @Test
    void shouldFailWhenAnswerIsNotAnArray() {
        assertThatThrownBy(
                        () ->
                                PhGppbBlacklistProvider.parse(
                                        "{\"detail\":\"Not found.\"}"
                                                .getBytes(StandardCharsets.UTF_8),
                                        READ_ON))
                .isInstanceOf(ListIngestionException.class);
    }
}
