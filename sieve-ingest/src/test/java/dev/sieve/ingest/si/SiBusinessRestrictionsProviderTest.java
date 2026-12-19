package dev.sieve.ingest.si;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SiBusinessRestrictionsProviderTest {

    private static final LocalDate READ_ON = LocalDate.of(2026, 12, 19);

    // Eleven restrictions of the real Erar API answer (read 2026-12-19).
    private static byte[] sampleBytes() throws Exception {
        try (InputStream in =
                SiBusinessRestrictionsProviderTest.class.getResourceAsStream(
                        "/si_kpk_sample.json")) {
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
    void shouldGroupRestrictionsBySubjectAndDropEndedOnesWhenSampleIsParsed() throws Exception {
        List<SanctionedEntity> all = SiBusinessRestrictionsProvider.parse(sampleBytes(), READ_ON);

        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ITS BARON Inženiring, trgovina in storitve d.o.o.",
                        "Kmetijsko gospodarstvo Anton Raduha",
                        "GL MONT, mehanska obdelava kovin, d.o.o.",
                        "VRTNARSTVO IN CVETLIČARSTVO BARBARA, PETRA PINTARIČ RUDAŠ, s.p.",
                        "Dream Sail d.o.o.",
                        "EcoSija, proizvodnja sveč, d.o.o.",
                        "Odvetniška družba Fašun, Melihen, Milač, Strojan, o.p., d.o.o.",
                        "GORES, družba za upravljanje z nepremičninami, d.o.o.");
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.SI_BUSINESS_RESTRICTIONS);
                            assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
    }

    @Test
    void shouldListEveryRestrictingBodyWhenSubjectHasSeveralRestrictions() throws Exception {
        SanctionedEntity baron =
                byName(
                        SiBusinessRestrictionsProvider.parse(sampleBytes(), READ_ON),
                        "ITS BARON Inženiring, trgovina in storitve d.o.o.");

        assertThat(baron.id()).isEqualTo("si-kpk-1263714000");
        assertThat(baron.identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.BUSINESS_REGISTRATION,
                                "1263714000",
                                "SI",
                                "Matična številka"));
        assertThat(baron.remarks().split("\n"))
                .containsExactly(
                        "Business restriction with DRŽAVNI ZBOR REPUBLIKE SLOVENIJE from 2026-04-10"
                                + " (poslovnega subjekta)",
                        "Business restriction with MESTNA OBČINA KRŠKO from 2023-07-15"
                                + " (poslovnega subjekta)",
                        "Business restriction with MESTNA OBČINA KRŠKO from 2014-10-22"
                                + " (poslovnega subjekta)");
        assertThat(baron.listedDate()).isEqualTo(Instant.parse("2014-10-22T00:00:00Z"));
        assertThat(baron.programs()).extracting(p -> p.code()).containsExactly("SI-KPK-ZINTPK-35");
        assertThat(baron.links()).hasSize(1);
    }

    @Test
    void shouldHashNameWhenSubjectHasNoRegistrationNumber() throws Exception {
        List<SanctionedEntity> all = SiBusinessRestrictionsProvider.parse(sampleBytes(), READ_ON);

        SanctionedEntity farm = byName(all, "Kmetijsko gospodarstvo Anton Raduha");
        assertThat(farm.id()).startsWith("si-kpk-").isNotEqualTo("si-kpk-");
        assertThat(farm.identifiers()).isEmpty();
        assertThat(farm.remarks()).endsWith("(kmetijskega gospodarstva)");

        SanctionedEntity dream = byName(all, "Dream Sail d.o.o.");
        assertThat(dream.identifiers()).isEmpty();
        assertThat(dream.remarks()).contains("MINISTRSTVO ZA GOSPODARSTVO, DELO IN ŠPORT");
        assertThat(dream.id()).isNotEqualTo(farm.id());
    }

    @Test
    void shouldKeepEndDateAndTransactionsWhenRestrictionHasThem() throws Exception {
        List<SanctionedEntity> all = SiBusinessRestrictionsProvider.parse(sampleBytes(), READ_ON);

        assertThat(byName(all, "EcoSija, proizvodnja sveč, d.o.o.").remarks())
                .isEqualTo(
                        "Business restriction with MINISTRSTVO ZA ZDRAVJE from 2026-06-10 until"
                                + " 2027-10-15 (poslovnega subjekta)");
        assertThat(
                        byName(
                                        all,
                                        "Odvetniška družba Fašun, Melihen, Milač, Strojan, o.p., d.o.o.")
                                .remarks())
                .endsWith("; 1 transaction recorded while it applied");
    }

    @Test
    void shouldDropRestrictionWhenItEndsBeforeReadDay() throws Exception {
        List<SanctionedEntity> later =
                SiBusinessRestrictionsProvider.parse(sampleBytes(), LocalDate.of(2027, 11, 1));

        assertThat(later).hasSize(7);
        assertThat(later)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("EcoSija, proizvodnja sveč, d.o.o.");
    }

    @Test
    void shouldFailWhenAnswerHoldsOnlyPartOfTheList() {
        byte[] partial =
                ("{\"count\":5108,\"next\":\"http://erar.si/app/api/omejitve/filtri?page_number=2\","
                                + "\"results\":[{\"subjekt_naziv\":\"X d.o.o.\"}]}")
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> SiBusinessRestrictionsProvider.parse(partial, READ_ON))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("raise the page size");
    }
}
