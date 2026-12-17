package dev.sieve.cli.snapshot;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.ukpsc.PscCompanyOwners;
import dev.sieve.ingest.ukpsc.PscOwner;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OwnersStepTest {

    private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

    @TempDir Path dir;

    @Test
    void shouldWriteOwnersUnderPublishedListedCompaniesOnly() throws Exception {
        List<PscCompanyOwners> owners =
                List.of(
                        new PscCompanyOwners(
                                "06527449",
                                List.of("UK_HMT/uk-RUS0001", "UK_HMT/uk-RUS9999"),
                                List.of(
                                        new PscOwner(
                                                "psc-abc",
                                                "person",
                                                "Maria Lindqvist",
                                                "Cyprus",
                                                "more than 25% of shares",
                                                25.0,
                                                LocalDate.of(2019, 5, 1),
                                                null),
                                        new PscOwner(
                                                "psc-def",
                                                "person",
                                                "Ivan Petrov",
                                                "Russia",
                                                "75% or more of shares",
                                                75.0,
                                                null,
                                                "UK_HMT/uk-RUS0002"))));
        FetchedSource uk =
                new FetchedSource(
                        ListSource.UK_HMT,
                        FetchedSource.Status.LOADED,
                        List.of(
                                entity("uk-RUS0001", EntityType.ENTITY, "Northwind Holdings"),
                                entity("uk-RUS0002", EntityType.INDIVIDUAL, "Ivan Petrov")),
                        Optional.empty(),
                        Duration.ZERO,
                        Optional.empty());

        int written =
                new OwnersStep(Clock.fixed(NOW, ZoneOffset.UTC)).write(owners, List.of(uk), dir);

        assertThat(written).isEqualTo(1);
        JsonNode file = new ObjectMapper().readTree(dir.resolve("owners.json").toFile());
        assertThat(file.path("generatedAt").asText()).isEqualTo(NOW.toString());
        JsonNode record = file.path("records").path("UK_HMT/uk-RUS0001");
        assertThat(record.path("company").asText()).isEqualTo("06527449");
        assertThat(record.path("owners")).hasSize(2);
        JsonNode first = record.path("owners").get(0);
        assertThat(first.path("n").asText()).isEqualTo("Maria Lindqvist");
        assertThat(first.path("since").asText()).isEqualTo("2019-05-01");
        assertThat(first.has("l")).isFalse();
        assertThat(record.path("owners").get(1).path("l").asText()).isEqualTo("UK_HMT/uk-RUS0002");
        // the record that was not published tonight gets nothing
        assertThat(file.path("records").has("UK_HMT/uk-RUS9999")).isFalse();
    }

    private static SanctionedEntity entity(String id, EntityType type, String name) {
        return new SanctionedEntity(
                id,
                type,
                ListSource.UK_HMT,
                new NameInfo(name, null, null, null, null, NameType.PRIMARY, null, null),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                List.of(),
                null,
                NOW);
    }
}
