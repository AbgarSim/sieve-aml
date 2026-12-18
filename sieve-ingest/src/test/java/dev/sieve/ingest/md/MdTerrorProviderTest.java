package dev.sieve.ingest.md;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class MdTerrorProviderTest {

    private final MdTerrorProvider provider =
            new MdTerrorProvider(
                    URI.create("https://example.invalid/"), HttpClient.newHttpClient());

    private static String row(String name) {
        return "<tr><td>" + name + "</td><td></td><td></td><td></td></tr>";
    }

    private List<SanctionedEntity> parse(String... names) throws Exception {
        StringBuilder html = new StringBuilder("<table>");
        for (String name : names) {
            html.append(row(name));
        }
        html.append("</table>");
        return provider.parseResponse(html.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldSkipRowWhenNameIsOnlyANumber() throws Exception {
        List<SanctionedEntity> entities = parse("42", "Doe John");

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Doe John");
    }

    @Test
    void shouldYieldNoEntitiesWhenAllNamesAreNumbers() throws Exception {
        assertThat(parse("1.", "2")).isEmpty();
    }

    @Test
    void shouldKeepLetterAliasesAndSkipNumericAliases() throws Exception {
        List<SanctionedEntity> entities = parse("Doe John alias Ivanov Ivan alias 7");

        assertThat(entities).hasSize(1);
        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Doe John");
        assertThat(entities.get(0).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Ivanov Ivan");
    }

    @Test
    void shouldKeepCyrillicNames() throws Exception {
        assertThat(parse("Иванов Иван"))
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("Иванов Иван");
    }
}
