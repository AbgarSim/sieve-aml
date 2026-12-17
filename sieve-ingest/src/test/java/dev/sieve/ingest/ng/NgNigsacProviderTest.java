package dev.sieve.ingest.ng;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NgNigsacProviderTest {

    // Pages of the real site (2026-12-17), list cut to four rows.
    private static String resource(String name) throws Exception {
        try (InputStream in = NgNigsacProviderTest.class.getResourceAsStream("/ng/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return NgNigsacProvider.parse(
                resource("list.html"),
                Map.of(
                        "IndSancDetails?id=1040", resource("ind_1040.html"),
                        "IndSancDetails?id=11", resource("ind_11.html"),
                        "EntSancDetails?id=2011", resource("ent_2011.html")));
    }

    @Test
    void shouldReadBothTables() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly("ng-nliswi.24", "ng-nliswi.10", "ng-nliswe.26", "ng-ent-11");
    }

    @Test
    void shouldMapIndividualDetails() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.listSource()).isEqualTo(ListSource.NG_NIGSAC);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("HASSANA OYIZA ISAH");
        assertThat(e.primaryName().givenName()).isEqualTo("HASSANA");
        assertThat(e.primaryName().familyName()).isEqualTo("ISAH");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1992, 9, 23));
        assertThat(e.placesOfBirth()).containsExactly("Nigeria");
        assertThat(e.nationalities()).containsExactly("Nigeria");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2024-03-18T00:00:00Z"));
        assertThat(e.remarks()).startsWith("Reason for designation: She is");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldFallBackToRecordDateWithoutSanctionDate() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-06-18T00:00:00Z"));
    }

    @Test
    void shouldMapEntityDetails() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName()).isEqualTo("GENERATION CURRENCY BDC LTD");
        assertThat(e.identifiers())
                .singleElement()
                .satisfies(
                        i -> {
                            assertThat(i.type()).isEqualTo(IdentifierType.REGISTRATION_NUMBER);
                            assertThat(i.value()).isEqualTo("RC 1555604");
                        });
        assertThat(e.remarks()).contains("ISWAP").contains("Incorporated: 2024-01-24");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-06-15T00:00:00Z"));
    }

    @Test
    void shouldKeepListRowWhenDetailsAreMissing() throws Exception {
        SanctionedEntity e = sample().get(3);
        assertThat(e.primaryName().fullName()).isEqualTo("SEFICUVI GLOBAL COMPANY");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldKeepBothRecordsWhenReferenceIsReused() throws Exception {
        String twice = resource("list.html").replace("NLISWi.24", "NLISWi.10");
        List<SanctionedEntity> entities =
                NgNigsacProvider.parse(
                        twice,
                        Map.of(
                                "IndSancDetails?id=1040", resource("ind_1040.html"),
                                "IndSancDetails?id=11", resource("ind_11.html")));
        assertThat(entities).extracting(SanctionedEntity::id).contains("ng-nliswi.10", "ng-ind-11");
    }

    @Test
    void shouldReadSiteDates() {
        assertThat(NgNigsacProvider.date("18/ 06 Jun/ 2026")).isEqualTo(LocalDate.of(2026, 6, 18));
        assertThat(NgNigsacProvider.date("")).isNull();
    }

    @Test
    void shouldFailWhenListIsGone() {
        assertThatThrownBy(() -> NgNigsacProvider.parse("<html></html>", Map.of()))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("page changed");
    }
}
