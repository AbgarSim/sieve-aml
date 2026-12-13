package dev.sieve.match.resolution;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.dedup.DeduplicationIndex;
import dev.sieve.core.dedup.DeduplicationResult;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.DeduplicatingMatchEngine;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.core.resolution.ResolutionDecision;
import dev.sieve.core.resolution.ResolutionDecisionStore;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.dedup.SimilarityDeduplicator;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EntityResolverTest {

    private final EntityResolver resolver = new EntityResolver(new SimilarityDeduplicator());

    private final SanctionedEntity ofac =
            person("ofac-sdn-1", ListSource.OFAC_SDN, "Ivan PETROV", 1970);
    private final SanctionedEntity eu =
            person("eu-1", ListSource.EU_CONSOLIDATED, "Ivan PETROV", 1970);
    private final SanctionedEntity uk = person("uk-1", ListSource.UK_HMT, "Olga SMIRNOVA", 1980);

    @Test
    void shouldGroupSamePartyAcrossListsWhenAutomaticMatchingFindsIt() {
        DeduplicationResult result = resolver.resolve(List.of(ofac, eu, uk), List.of());

        assertThat(result.entityToCanonicalId().get("eu-1")).isEqualTo("entity-ofac-sdn-1");
        assertThat(result.entityToCanonicalId().get("ofac-sdn-1")).isEqualTo("entity-ofac-sdn-1");
        assertThat(result.entityToCanonicalId().get("uk-1")).isEqualTo("entity-uk-1");
        assertThat(result.mergedGroups()).isEqualTo(1);
    }

    @Test
    void shouldKeepRecordsApartWhenSplitDecided() {
        DeduplicationResult result =
                resolver.resolve(
                        List.of(ofac, eu, uk),
                        List.of(
                                decision(
                                        "d1",
                                        ResolutionDecision.Kind.SPLIT,
                                        "ofac-sdn-1",
                                        "eu-1")));

        assertThat(result.entityToCanonicalId().get("eu-1")).isEqualTo("entity-eu-1");
        assertThat(result.entityToCanonicalId().get("ofac-sdn-1")).isEqualTo("entity-ofac-sdn-1");
        assertThat(result.mergedGroups()).isZero();
    }

    @Test
    void shouldJoinRecordsWhenMergeDecided() {
        DeduplicationResult result =
                resolver.resolve(
                        List.of(ofac, eu, uk),
                        List.of(decision("d1", ResolutionDecision.Kind.MERGE, "uk-1", "eu-1")));

        assertThat(result.entityToCanonicalId().get("uk-1")).isEqualTo("entity-ofac-sdn-1");
        assertThat(result.canonicalEntities().get("entity-ofac-sdn-1").sourceEntities())
                .containsOnlyKeys(
                        ListSource.OFAC_SDN, ListSource.EU_CONSOLIDATED, ListSource.UK_HMT);
    }

    @Test
    void shouldApplyLaterDecisionWhenTwoDisagree() {
        DeduplicationResult result =
                resolver.resolve(
                        List.of(ofac, eu, uk),
                        List.of(
                                decision("d1", ResolutionDecision.Kind.SPLIT, "ofac-sdn-1", "eu-1"),
                                decision(
                                        "d2",
                                        ResolutionDecision.Kind.MERGE,
                                        "ofac-sdn-1",
                                        "eu-1")));

        assertThat(result.entityToCanonicalId().get("eu-1")).isEqualTo("entity-ofac-sdn-1");
    }

    @Test
    void shouldKeepDecisionWhenRecordIsMissingAndApplyItAfterRefresh() {
        List<ResolutionDecision> decisions =
                List.of(decision("d1", ResolutionDecision.Kind.SPLIT, "ofac-sdn-1", "eu-1"));
        DeduplicationResult without = resolver.resolve(List.of(ofac, uk), decisions);
        assertThat(without.entityToCanonicalId()).doesNotContainKey("eu-1");

        DeduplicationResult refreshed = resolver.resolve(List.of(ofac, eu, uk), decisions);
        assertThat(refreshed.entityToCanonicalId().get("eu-1")).isEqualTo("entity-eu-1");
    }

    @Test
    void shouldCollapseScreeningToOneResultPerEntityAndSurviveRefresh() {
        EntityIndex index = new InMemoryEntityIndex();
        index.addAll(List.of(ofac, eu, uk));
        DeduplicationIndex resolution = new DeduplicationIndex();
        ResolutionDecisionStore store = ResolutionDecisionStore.inMemory();
        try (EntityResolutionService service =
                new EntityResolutionService(index, resolver, store, resolution)) {
            service.resolveNow();
            DeduplicatingMatchEngine engine =
                    new DeduplicatingMatchEngine(
                            new CompositeMatchEngine(
                                    List.of(new ExactMatchEngine(), new FuzzyMatchEngine())),
                            resolution);
            assertThat(engine.screen(ScreeningRequest.of("Ivan Petrov", 0.8), index)).hasSize(1);

            service.decide(ResolutionDecision.Kind.SPLIT, "ofac-sdn-1", "eu-1", "analyst", null);
            service.resolveNow();
            assertThat(engine.screen(ScreeningRequest.of("Ivan Petrov", 0.8), index)).hasSize(2);

            index.replaceSource(ListSource.EU_CONSOLIDATED, List.of(eu));
            service.resolveNow();
            assertThat(resolution.canonicalIdOf("eu-1")).contains("entity-eu-1");
        }
    }

    private static ResolutionDecision decision(
            String id, ResolutionDecision.Kind kind, String a, String b) {
        return new ResolutionDecision(id, kind, a, b, Instant.EPOCH, "", "");
    }

    private static SanctionedEntity person(String id, ListSource source, String name, int year) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                source,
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
                null,
                null,
                null,
                null,
                List.of(LocalDate.of(year, 5, 12)),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH,
                Set.of(RiskTopic.SANCTION),
                null,
                null);
    }
}
