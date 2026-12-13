package dev.sieve.ingest.ch;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.SanctionedEntity;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChSecoProviderTest {

    private static final String XML =
            """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <swiss-sanctions-list list-type="whole-list" date="2026-09-28">
              <target ssid="5300">
                <individual>
                  <identity ssid="5301" main="true">
                    <name ssid="5302" name-type="primary-name">
                      <name-part order="1" name-part-type="whole-name"><value>Vladimir Peftiev</value></name-part>
                    </name>
                  </identity>
                </individual>
              </target>
              <target ssid="5817">
                <entity>
                  <identity ssid="5818" main="true">
                    <name ssid="5819" name-type="primary-name">
                      <name-part order="1" name-part-type="whole-name"><value>LLC Delovaya Set</value></name-part>
                    </name>
                  </identity>
                  <justification ssid="23591">Entity controlled by Vladimir Peftiev.</justification>
                  <relation ssid="6010" target-id="5300" relation-type="related-to"></relation>
                </entity>
                <modification modification-type="amended">
                  <removed><relation ssid="6009" target-id="9702" relation-type="related-to"></relation></removed>
                </modification>
              </target>
            </swiss-sanctions-list>
            """;

    @Test
    void shouldLinkTargetsByTheirRelationElementsOutsideTheModificationHistory() {
        List<SanctionedEntity> entities =
                new ChSecoProvider(URI.create("https://localhost/test"))
                        .parseResponse(XML.strip().getBytes(StandardCharsets.UTF_8));

        assertThat(entities).extracting(SanctionedEntity::id).containsExactly("ch-5300", "ch-5817");
        assertThat(entities.get(0).relations()).isEmpty();
        assertThat(entities.get(1).relations())
                .containsExactly(
                        new Relation(
                                RelationType.LINKED,
                                "ch-5300",
                                ChSecoProvider.RELATED_ROLE,
                                null,
                                null,
                                null));
    }

    @Test
    void shouldTypeAVesselObjectAsAVesselWithItsImoNumberWhenTheListWritesItAsAnObject() {
        String xml =
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <swiss-sanctions-list list-type="whole-list" date="2026-12-13">
                  <target ssid="135854">
                    <sanctions-set-id>135853</sanctions-set-id>
                    <foreign-identifier>LYe.006</foreign-identifier>
                    <object object-type="vessel">
                      <identity ssid="135856" main="true">
                        <name ssid="135857" name-type="primary-name" quality="good" lang="eng">
                          <name-part order="1" name-part-type="whole-name"><value>Avax</value></name-part>
                        </name>
                      </identity>
                      <other-information ssid="138655">IMO: 9058713. Listed pursuant to paragraphs 10(a) of resolution 2146 (2014).</other-information>
                    </object>
                  </target>
                </swiss-sanctions-list>
                """;

        List<SanctionedEntity> entities =
                new ChSecoProvider(URI.create("https://localhost/test"))
                        .parseResponse(xml.strip().getBytes(StandardCharsets.UTF_8));

        assertThat(entities).hasSize(1);
        assertThat(entities.get(0).entityType()).isEqualTo(EntityType.VESSEL);
        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Avax");
        assertThat(entities.get(0).identifiers())
                .containsExactly(new Identifier(IdentifierType.IMO_NUMBER, "9058713", null, null));
    }

    @Test
    void shouldTypeObjectsByTheirObjectType() {
        assertThat(ChSecoProvider.objectType("vessel")).isEqualTo(EntityType.VESSEL);
        assertThat(ChSecoProvider.objectType("aircraft")).isEqualTo(EntityType.AIRCRAFT);
        assertThat(ChSecoProvider.objectType("other")).isEqualTo(EntityType.ENTITY);
        assertThat(ChSecoProvider.objectType(null)).isEqualTo(EntityType.ENTITY);
    }
}
