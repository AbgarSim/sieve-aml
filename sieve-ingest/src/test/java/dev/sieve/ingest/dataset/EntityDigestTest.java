package dev.sieve.ingest.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Provenance;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import dev.sieve.core.model.SourcedValue;
import dev.sieve.core.model.ValueKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EntityDigestTest {

    private static final Instant FIRST_SEEN = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant LAST_SEEN = Instant.parse("2026-01-02T00:00:00Z");

    /** Builds the same record every time, with one field changed where a test says so. */
    private static final class RecordBuilder {

        private String primaryName = "Ivan Petrov";
        private List<NameInfo> aliases = List.of(name("Ivan Petroff", NameType.AKA));
        private List<Identifier> identifiers =
                List.of(new Identifier(IdentifierType.PASSPORT, "AB123456", null, null));
        private List<LocalDate> datesOfBirth = List.of(LocalDate.of(1965, 3, 1));
        private List<SanctionsProgram> programs =
                List.of(new SanctionsProgram("SDGT", null, ListSource.OFAC_SDN));
        private Instant lastUpdated = LAST_SEEN;
        private List<SourcedValue> provenance = seenBetween(FIRST_SEEN, LAST_SEEN);

        RecordBuilder primaryName(String primaryName) {
            this.primaryName = primaryName;
            return this;
        }

        RecordBuilder aliases(List<NameInfo> aliases) {
            this.aliases = aliases;
            return this;
        }

        RecordBuilder identifiers(List<Identifier> identifiers) {
            this.identifiers = identifiers;
            return this;
        }

        RecordBuilder datesOfBirth(List<LocalDate> datesOfBirth) {
            this.datesOfBirth = datesOfBirth;
            return this;
        }

        RecordBuilder programs(List<SanctionsProgram> programs) {
            this.programs = programs;
            return this;
        }

        RecordBuilder lastUpdated(Instant lastUpdated) {
            this.lastUpdated = lastUpdated;
            return this;
        }

        RecordBuilder provenance(List<SourcedValue> provenance) {
            this.provenance = provenance;
            return this;
        }

        SanctionedEntity build() {
            return new SanctionedEntity(
                    "ofac-1",
                    EntityType.INDIVIDUAL,
                    ListSource.OFAC_SDN,
                    name(primaryName, NameType.PRIMARY),
                    aliases,
                    null,
                    identifiers,
                    null,
                    null,
                    datesOfBirth,
                    null,
                    null,
                    programs,
                    Instant.parse("2025-06-01T00:00:00Z"),
                    lastUpdated,
                    Set.of(RiskTopic.SANCTION),
                    null,
                    provenance);
        }
    }

    private static NameInfo name(String fullName, NameType type) {
        return new NameInfo(
                fullName, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    private static List<SourcedValue> seenBetween(Instant firstSeen, Instant lastSeen) {
        return List.of(
                new SourcedValue(
                        ValueKind.NAME,
                        "Ivan Petrov",
                        new Provenance(ListSource.OFAC_SDN, null, firstSeen, lastSeen)));
    }

    private static long baseDigest() {
        return EntityDigest.of(new RecordBuilder().build());
    }

    @Test
    void shouldGiveSameDigestForTheSameRecord() {
        assertThat(EntityDigest.of(new RecordBuilder().build())).isEqualTo(baseDigest());
    }

    @Test
    void shouldIgnoreLastUpdatedWhenOnlyTheFetchTimeChanges() {
        SanctionedEntity refetched =
                new RecordBuilder().lastUpdated(Instant.parse("2026-02-01T00:00:00Z")).build();

        assertThat(EntityDigest.of(refetched)).isEqualTo(baseDigest());
    }

    @Test
    void shouldIgnoreProvenanceDatesWhenOnlyFirstAndLastSeenChange() {
        SanctionedEntity refetched =
                new RecordBuilder()
                        .provenance(
                                seenBetween(
                                        Instant.parse("2025-12-01T00:00:00Z"),
                                        Instant.parse("2026-02-01T00:00:00Z")))
                        .build();

        assertThat(EntityDigest.of(refetched)).isEqualTo(baseDigest());
    }

    @Test
    void shouldChangeDigestWhenTheNameChanges() {
        SanctionedEntity changed = new RecordBuilder().primaryName("Ivan Smirnov").build();

        assertThat(EntityDigest.of(changed)).isNotEqualTo(baseDigest());
    }

    @Test
    void shouldChangeDigestWhenAnAliasChanges() {
        SanctionedEntity changed =
                new RecordBuilder().aliases(List.of(name("Vanya Petrov", NameType.AKA))).build();

        assertThat(EntityDigest.of(changed)).isNotEqualTo(baseDigest());
    }

    @Test
    void shouldChangeDigestWhenTheDateOfBirthChanges() {
        SanctionedEntity changed =
                new RecordBuilder().datesOfBirth(List.of(LocalDate.of(1965, 3, 2))).build();

        assertThat(EntityDigest.of(changed)).isNotEqualTo(baseDigest());
    }

    @Test
    void shouldChangeDigestWhenAnIdentifierChanges() {
        SanctionedEntity changed =
                new RecordBuilder()
                        .identifiers(
                                List.of(
                                        new Identifier(
                                                IdentifierType.PASSPORT, "CD789012", null, null)))
                        .build();

        assertThat(EntityDigest.of(changed)).isNotEqualTo(baseDigest());
    }

    @Test
    void shouldChangeDigestWhenTheProgrammeChanges() {
        SanctionedEntity changed =
                new RecordBuilder()
                        .programs(List.of(new SanctionsProgram("IRAN", null, ListSource.OFAC_SDN)))
                        .build();

        assertThat(EntityDigest.of(changed)).isNotEqualTo(baseDigest());
    }
}
