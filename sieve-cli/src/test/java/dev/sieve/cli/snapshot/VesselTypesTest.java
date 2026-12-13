package dev.sieve.cli.snapshot;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VesselTypesTest {

    @Test
    void shouldTypeAnEntityAsAVesselWhenItsImoNumberAndNameBelongToAListedShip() {
        SanctionedEntity uk =
                entity("uk-LIB0079", ListSource.UK_HMT, EntityType.VESSEL, "AVAX", null, "9058713");
        SanctionedEntity un =
                entity(
                        "un-LYe.006",
                        ListSource.UN_CONSOLIDATED,
                        EntityType.ENTITY,
                        "AVAX",
                        "IMO: 9058713. Listed pursuant to paragraphs 10(a) of resolution 2146.",
                        null);

        List<SanctionedEntity> out = entities(VesselTypes.apply(sources(uk, un)));

        assertThat(out)
                .extracting(SanctionedEntity::entityType)
                .containsExactly(EntityType.VESSEL, EntityType.VESSEL);
        assertThat(out.get(1).identifiers()).isEmpty();
        assertThat(out.get(0)).isSameAs(uk);
    }

    @Test
    void shouldKeepACompanyWhoseRemarksNameAShipItOwns() {
        SanctionedEntity ship =
                entity("ofac-1", ListSource.OFAC_SDN, EntityType.VESSEL, "AVAX", null, "9058713");
        SanctionedEntity owner =
                entity(
                        "un-2",
                        ListSource.UN_CONSOLIDATED,
                        EntityType.ENTITY,
                        "AVAX SHIPPING LTD",
                        "Registered owner of the vessel AVAX (IMO 9058713).",
                        null);

        List<SanctionedEntity> out = entities(VesselTypes.apply(sources(ship, owner)));

        assertThat(out.get(1)).isSameAs(owner);
    }

    @Test
    void shouldNeverRetypeAPerson() {
        SanctionedEntity ship =
                entity("ofac-1", ListSource.OFAC_SDN, EntityType.VESSEL, "AVAX", null, "9058713");
        SanctionedEntity person =
                entity(
                        "un-3",
                        ListSource.UN_CONSOLIDATED,
                        EntityType.INDIVIDUAL,
                        "AVAX",
                        "Master of IMO 9058713",
                        null);

        assertThat(entities(VesselTypes.apply(sources(ship, person))).get(1)).isSameAs(person);
    }

    private static List<FetchedSource> sources(SanctionedEntity... entities) {
        return java.util.Arrays.stream(entities)
                .map(
                        e ->
                                new FetchedSource(
                                        e.listSource(),
                                        FetchedSource.Status.LOADED,
                                        List.of(e),
                                        Optional.empty(),
                                        Duration.ZERO,
                                        Optional.empty()))
                .toList();
    }

    private static List<SanctionedEntity> entities(List<FetchedSource> sources) {
        return sources.stream().flatMap(s -> s.entities().stream()).toList();
    }

    private static SanctionedEntity entity(
            String id,
            ListSource source,
            EntityType type,
            String name,
            String remarks,
            String imo) {
        return new SanctionedEntity(
                id,
                type,
                source,
                new NameInfo(name, null, null, null, null, NameType.PRIMARY, null, null),
                List.of(),
                List.of(),
                imo == null
                        ? List.of()
                        : List.of(new Identifier(IdentifierType.IMO_NUMBER, imo, null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                remarks,
                List.of(),
                null,
                null);
    }
}
