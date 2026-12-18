package dev.sieve.ingest.mc;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class McFundFreezingProviderTest {

    @Test
    void shouldParseNonWithdrawalEntitiesAndSkipWithdrawals() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(6);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Ivan PETROV",
                        "EXAMPLE TRADING LLC",
                        "EXAMPLE STAR",
                        "EXAMPLE AIRCRAFT",
                        "DATE TEST",
                        "COMMA TEST");

        assertThat(entities)
                .allSatisfy(
                        entity -> {
                            assertThat(entity.listSource())
                                    .isEqualTo(ListSource.MC_FUND_FREEZING);
                            assertThat(entity.id()).startsWith("mc-");
                        });

        assertThat(entities.get(0).id()).isEqualTo("mc-1001");
    }

    @Test
    void shouldParseIndividualDetails() throws Exception {
        SanctionedEntity individual = parse().get(0);

        assertThat(individual.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(individual.primaryName().givenName()).isEqualTo("Ivan");
        assertThat(individual.primaryName().familyName()).isEqualTo("PETROV");

        assertThat(individual.aliases())
                .extracting(alias -> alias.fullName())
                .containsExactly("Ivan Petroff", "I. Petrov");

        assertThat(individual.aliases())
                .allSatisfy(alias -> assertThat(alias.nameType()).isEqualTo(NameType.AKA));

        assertThat(individual.nationalities())
                .containsExactly("Russie", "Serbie", "France", "Allemagne");
        assertThat(individual.datesOfBirth()).containsExactly(LocalDate.of(1970, 3, 12));
        assertThat(individual.placesOfBirth()).containsExactly("Moscou");
        assertThat(individual.programs().get(0).code()).isEqualTo("Ukraine");
    }

    @Test
    void shouldParseIsoDateFormat() throws Exception {
        SanctionedEntity entity =
                parse().stream()
                        .filter(e -> e.id().equals("mc-1006"))
                        .findFirst()
                        .orElseThrow();

        assertThat(entity.datesOfBirth()).containsExactly(LocalDate.of(1985, 6, 20));
    }

    @Test
    void shouldParseDateWithTrailingComma() throws Exception {
        SanctionedEntity entity =
                parse().stream()
                        .filter(e -> e.id().equals("mc-1007"))
                        .findFirst()
                        .orElseThrow();

        assertThat(entity.datesOfBirth()).containsExactly(LocalDate.of(1990, 8, 15));
    }

    @Test
    void shouldMapEntityTypes() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities.get(1).entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(entities.get(2).entityType()).isEqualTo(EntityType.VESSEL);
        assertThat(entities.get(3).entityType()).isEqualTo(EntityType.AIRCRAFT);
    }

    @Test
    void shouldSkipRecordsWithoutName() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).noneMatch(entity -> entity.id().equals("mc-1008"));
    }

    private static List<SanctionedEntity> parse() throws Exception {
        try (InputStream in =
                McFundFreezingProviderTest.class.getResourceAsStream(
                        "/mc_fund_freezing_sample.json")) {
            return new McFundFreezingProvider(
                            URI.create("http://localhost"), HttpClient.newHttpClient())
                    .parseResponse(in.readAllBytes());
        }
    }
}
