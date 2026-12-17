package dev.sieve.server.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Keeps the Spring server's record JSON in step with {@code docs/api/entity-fields.txt}, the list
 * both servers are checked against.
 */
class EntityFieldsTest {

    @Test
    void entityDtoShouldHaveTheSharedFields() throws Exception {
        List<String> expected =
                Files.readAllLines(Path.of("..", "docs", "api", "entity-fields.txt")).stream()
                        .map(String::strip)
                        .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                        .toList();
        List<String> actual =
                Arrays.stream(EntityDto.class.getRecordComponents())
                        .map(RecordComponent::getName)
                        .toList();
        assertThat(actual).containsExactlyElementsOf(expected);
    }
}
