package dev.sieve.server.handler;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Keeps the Vert.x server's record JSON in step with {@code docs/api/entity-fields.txt}, the list
 * both servers are checked against.
 */
class EntityJsonTest {

    @Test
    void shouldWriteTheSharedFields() throws Exception {
        List<String> expected =
                Files.readAllLines(Path.of("..", "docs", "api", "entity-fields.txt")).stream()
                        .map(String::strip)
                        .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                        .toList();
        SanctionedEntity entity =
                new SanctionedEntity(
                        "1",
                        EntityType.INDIVIDUAL,
                        ListSource.OFAC_SDN,
                        new NameInfo(
                                "PETROV, Ivan",
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                ScriptType.LATIN),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        Instant.EPOCH);
        assertThat(EntityJson.entity(entity).keySet())
                .containsExactlyInAnyOrderElementsOf(expected);
    }
}
