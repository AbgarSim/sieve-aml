package dev.sieve.ingest.eu;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class EuJournalProviderTest {

    private final EuJournalProvider provider =
            new EuJournalProvider(URI.create("https://localhost/test"));

    @Test
    void shouldReturnEuJournalSource() {
        assertThat(provider.source()).isEqualTo(ListSource.EU_JOURNAL);
    }

    @Test
    void shouldParsePersonWithAliasAndBirthdate() throws IOException {
        SanctionedEntity ivan = loadEntities().get(0);

        assertThat(ivan.id()).isEqualTo("eu-oj-101");
        assertThat(ivan.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(ivan.listSource()).isEqualTo(ListSource.EU_JOURNAL);
        assertThat(ivan.primaryName().fullName()).isEqualTo("Ivan Petrov");
        assertThat(ivan.primaryName().givenName()).isEqualTo("Ivan");
        assertThat(ivan.primaryName().familyName()).isEqualTo("Petrov");
        assertThat(ivan.aliases()).hasSize(1);
        assertThat(ivan.aliases().get(0).fullName()).isEqualTo("Vanya Petrov");
        assertThat(ivan.aliases().get(0).nameType()).isEqualTo(NameType.AKA);
        assertThat(ivan.datesOfBirth()).containsExactly(LocalDate.of(1975, 3, 4));
        assertThat(ivan.nationalities()).containsExactly("RU");
        assertThat(ivan.programs()).hasSize(1);
        assertThat(ivan.programs().get(0).code()).isEqualTo("RUS");
    }

    @Test
    void shouldParseEnterpriseWithTwoProgrammes() throws IOException {
        SanctionedEntity company = loadEntities().get(1);

        assertThat(company.id()).isEqualTo("eu-oj-102");
        assertThat(company.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(company.primaryName().fullName()).isEqualTo("Example Trading Ltd");
        assertThat(company.programs().stream().map(p -> p.code()).toList())
                .containsExactly("RUS", "BLR");
    }

    @Test
    void shouldSkipEntityWithoutAName() throws IOException {
        // the sample has 3 entities, but one has no nameAlias
        assertThat(loadEntities()).hasSize(2);
    }

    private List<SanctionedEntity> loadEntities() throws IOException {
        try (InputStream is =
                getClass().getClassLoader().getResourceAsStream("eu_journal_test_sample.xml")) {
            assertThat(is).isNotNull();
            return provider.parseResponse(is.readAllBytes());
        }
    }
}
