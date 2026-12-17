package dev.sieve.ingest.cz;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CzTerroristsProviderTest {

    private static List<SanctionedEntity> parse() throws Exception {
        try (InputStream in =
                CzTerroristsProviderTest.class.getResourceAsStream("/cz_terrorists_sample.json")) {
            return CzTerroristsProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryPersonAndGroupInTheAnnex() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(49);
        assertThat(entities.stream().filter(e -> e.entityType() == EntityType.INDIVIDUAL))
                .hasSize(31);
        assertThat(entities.stream().filter(e -> e.entityType() == EntityType.ORGANIZATION))
                .hasSize(18);
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.listSource()).isEqualTo(ListSource.CZ_TERRORISTS));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldParsePeoplesBirthDetailsAndIdentityCards() throws Exception {
        SanctionedEntity first = parse().get(0);

        assertThat(first.primaryName().fullName()).isEqualTo("Itziar ALBERDI URANGA");
        assertThat(first.primaryName().familyName()).isEqualTo("ALBERDI URANGA");
        assertThat(first.datesOfBirth()).containsExactly(LocalDate.of(1963, 10, 7));
        assertThat(first.placesOfBirth()).containsExactly("Durangu, Biskajsko (Španělsko)");
        assertThat(first.identifiers()).extracting(Identifier::value).containsExactly("78.865.693");
        assertThat(first.remarks()).isEqualTo("aktivistka „ETA“");
        assertThat(parse())
                .filteredOn(e -> e.entityType() == EntityType.INDIVIDUAL)
                .allSatisfy(p -> assertThat(p.datesOfBirth()).hasSize(1));
    }

    @Test
    void shouldTurnGroupNamesAcronymsAndTranslationsIntoAliases() throws Exception {
        SanctionedEntity cira =
                parse().stream()
                        .filter(
                                e ->
                                        e.primaryName()
                                                .fullName()
                                                .equals("Continuity Irish Republican Army"))
                        .findFirst()
                        .orElseThrow();

        assertThat(cira.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("CIRA", "Pokračující Irská republikánská armáda");
        SanctionedEntity eta =
                parse().stream()
                        .filter(e -> e.primaryName().fullName().equals("Euskadi Ta Askatasuna"))
                        .findFirst()
                        .orElseThrow();
        assertThat(eta.aliases())
                .extracting(NameInfo::fullName)
                .contains("Tierra Vasca y Libertad", "ETA");
        assertThat(eta.remarks()).contains("Xaki");
    }
}
