package dev.sieve.ingest.fr;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.SanctionedEntity;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class FrTresorProviderTest {

    private static final String JSON =
            """
            {"Publications": {"PublicationDetail": [
              {"IdRegistre": 9337, "Nature": "Personne morale", "Nom": "AVAX",
               "RegistreDetail": [{"TypeChamp": "IDENTIFICATION", "Valeur": [
                 {"Identification": "Flag State: Cameroon"},
                 {"Identification": "As of 4 April 2026, the vessel was located near Benghazi."}]}]},
              {"IdRegistre": 100, "Nature": "Personne morale", "Nom": "Volgotanker",
               "RegistreDetail": [{"TypeChamp": "IDENTIFICATION", "Valeur": [
                 {"Identification": "IMO number: 4032815"}]}]},
              {"IdRegistre": 101, "Nature": "Personne physique", "Nom": "DOE"}
            ]}}
            """;

    @Test
    void shouldTypeALegalPersonWithAFlagStateAsAVessel() throws Exception {
        List<SanctionedEntity> entities =
                new FrTresorProvider().parseResponse(JSON.getBytes(StandardCharsets.UTF_8));

        assertThat(entities)
                .extracting(SanctionedEntity::entityType)
                .containsExactly(EntityType.VESSEL, EntityType.ENTITY, EntityType.INDIVIDUAL);
    }
}
