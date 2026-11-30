package dev.sieve.match;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RecordTypesTest {

    @Test
    void shouldMatchIndividualAsEntityWhenNameHoldsOrganisationWord() {
        assertThat(RecordTypes.matchType(EntityType.INDIVIDUAL, "petrov trading llc"))
                .isEqualTo(EntityType.ENTITY);
        assertThat(
                        RecordTypes.matchType(
                                EntityType.INDIVIDUAL,
                                "china electronics technology group corporation"))
                .isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldKeepDeclaredTypeWhenNameIsAPersonName() {
        assertThat(RecordTypes.matchType(EntityType.INDIVIDUAL, "ivan petrov"))
                .isEqualTo(EntityType.INDIVIDUAL);
        // Short legal forms that are also name parts do not count
        assertThat(RecordTypes.matchType(EntityType.INDIVIDUAL, "sia as ab"))
                .isEqualTo(EntityType.INDIVIDUAL);
        assertThat(RecordTypes.matchType(EntityType.COMPANY, "ivan petrov"))
                .isEqualTo(EntityType.COMPANY);
    }

    @Test
    void shouldNotReturnCompaniesWhenEveryEngineScreensAPerson() {
        InMemoryEntityIndex index = new InMemoryEntityIndex();
        index.addAll(
                List.of(
                        entity("1", "Ivan Petrov", EntityType.INDIVIDUAL),
                        entity("2", "Ivan Petrov", EntityType.COMPANY),
                        entity("3", "Ivan Petrov LLC", EntityType.INDIVIDUAL),
                        entity("4", "Ivan Petrov", EntityType.ENTITY)));
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        MatchEngine engine =
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(cache, ngrams),
                                new FuzzyMatchEngine(cache, ngrams),
                                new PhoneticMatchEngine(cache, ngrams),
                                new TokenMatchEngine(cache, ngrams)));

        List<MatchResult> person =
                engine.screen(
                        new ScreeningRequest(
                                "Ivan Petrov",
                                Optional.of(EntityType.INDIVIDUAL),
                                Optional.empty(),
                                0.70),
                        index);
        List<MatchResult> anyType = engine.screen(ScreeningRequest.of("Ivan Petrov", 0.70), index);

        assertThat(person).extracting(r -> r.entity().id()).containsExactly("1");
        assertThat(anyType).extracting(r -> r.entity().id()).contains("1", "2", "3", "4");
    }

    private static SanctionedEntity entity(String id, String name, EntityType type) {
        return new SanctionedEntity(
                id,
                type,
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
                null);
    }
}
