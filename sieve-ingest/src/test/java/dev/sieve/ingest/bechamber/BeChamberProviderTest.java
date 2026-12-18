package dev.sieve.ingest.bechamber;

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

class BeChamberProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                BeChamberProviderTest.class.getResourceAsStream("/be_chamber_sample.html")) {
            return BeChamberProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("be-mp-07757", "be-mp-06731", "be-mp-06805");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Daerden Frédéric");
        assertThat(m.nationalities()).containsExactly("BE");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Belgian Chamber of Representatives (legislature 56); group: PS");
    }

    @Test
    void keepsGroupNamesAsWritten() throws IOException {
        assertThat(sample().get(2).remarks()).endsWith("; group: cd&v");
    }

    @Test
    void failsOnAPageWithoutMembers() {
        assertThatThrownBy(() -> BeChamberProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
