package dev.sieve.ingest.rsassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RsNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                RsNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/rs_assembly_deputies.html")) {
            return RsNationalAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEveryDeputyOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("rs-mp-1435", "rs-mp-1572", "rs-mp-1596");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsADeputy() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("ABRAMOVIC NENAD");
        assertThat(m.primaryName().givenName()).isEqualTo("NENAD");
        assertThat(m.primaryName().familyName()).isEqualTo("ABRAMOVIC");
        assertThat(m.nationalities()).containsExactly("RS");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Serbia; party: SNS; hometown:"
                                + " Belgrade, Zvezdara; born 1968");
    }

    @Test
    void readsCompoundFamilyNamesAndNoParty() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(2).primaryName().familyName()).isEqualTo("ANTIC PERIZ");
        assertThat(entities.get(2).primaryName().givenName()).isEqualTo("JELENA");
        assertThat(entities.get(1).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Serbia; hometown: Kragujevac; born 1977");
    }

    @Test
    void failsOnAPageWithoutDeputies() {
        assertThatThrownBy(() -> RsNationalAssemblyProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
