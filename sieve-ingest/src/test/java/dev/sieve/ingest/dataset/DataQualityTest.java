package dev.sieve.ingest.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.geo.CountryNormalizer;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DataQualityTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC);

    private final DataQuality quality =
            new DataQuality(DataQuality.Limits.standard(), CountryNormalizer.standard(), CLOCK);

    private static SanctionedEntity person(
            String id,
            String name,
            List<LocalDate> born,
            List<String> nationalities,
            String addressCountry) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                addressCountry == null
                        ? null
                        : List.of(new Address(null, null, null, null, addressCountry, null)),
                null,
                nationalities,
                null,
                born,
                null,
                null,
                null,
                null,
                Instant.EPOCH);
    }

    @Test
    void shouldPassACleanList() {
        QualityReport report =
                quality.check(
                        ListSource.OFAC_SDN,
                        3,
                        List.of(
                                person(
                                        "1",
                                        "Ivan Petrov",
                                        List.of(LocalDate.of(1965, 3, 1)),
                                        List.of("Russia"),
                                        "Russian Federation"),
                                person("2", "Анна Иванова", null, List.of("UA"), null)));

        assertThat(report.passed()).isTrue();
        assertThat(report.records()).isEqualTo(2);
        assertThat(report.version()).isEqualTo(3);
        assertThat(report.failed()).isEmpty();
        assertThat(report.completeness())
                .containsEntry("dateOfBirth", 0.5)
                .containsEntry("country", 1.0);
    }

    @Test
    void shouldFailEachCheckBeyondItsLimit() {
        List<SanctionedEntity> records = new ArrayList<>();
        records.add(person("1", "18", null, null, null));
        records.add(
                person(
                        "1",
                        "Ivan Petrov",
                        List.of(LocalDate.of(2031, 1, 1), LocalDate.of(1066, 1, 1)),
                        List.of("Atlantis"),
                        null));
        records.add(
                person(
                        "3",
                        "Olga Sidorova",
                        List.of(LocalDate.of(1970, 1, 1)),
                        List.of("Russia; Ukraine"),
                        "Russia"));

        QualityReport report = quality.check(ListSource.OFAC_SDN, 4, records);

        assertThat(report.passed()).isFalse();
        assertThat(report.failed())
                .extracting(QualityReport.Check::name)
                .containsExactly(
                        "unusable-name", "duplicate-id", "bad-birth-date", "unresolved-country");
        QualityReport.Check countries =
                report.checks().stream()
                        .filter(c -> c.name().equals("unresolved-country"))
                        .findFirst()
                        .orElseThrow();
        assertThat(countries.count()).isEqualTo(1);
        assertThat(countries.total()).isEqualTo(3);
        assertThat(countries.examples()).containsExactly("Atlantis");
        QualityReport.Check births =
                report.checks().stream()
                        .filter(c -> c.name().equals("bad-birth-date"))
                        .findFirst()
                        .orElseThrow();
        assertThat(births.count()).isEqualTo(2);
        assertThat(births.examples()).containsExactly("1: 2031-01-01", "1: 1066-01-01");
    }

    @Test
    void shouldFailAnEmptyList() {
        QualityReport report = quality.check(ListSource.OFAC_SDN, 1, List.of());
        assertThat(report.passed()).isFalse();
        assertThat(report.failed())
                .extracting(QualityReport.Check::name)
                .containsExactly("records");
    }
}
