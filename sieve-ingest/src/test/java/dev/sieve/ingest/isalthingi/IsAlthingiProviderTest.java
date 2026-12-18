package dev.sieve.ingest.isalthingi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class IsAlthingiProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                IsAlthingiProviderTest.class.getResourceAsStream("/is_althingi_sample.xml")) {
            return IsAlthingiProvider.parse(in.readAllBytes());
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("is-mp-1510", "is-mp-1538", "is-mp-1413");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Alma D. Möller");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1961, 6, 24));
        assertThat(m.nationalities()).containsExactly("IS");
        assertThat(m.remarks()).isEqualTo("Member of the Althingi of Iceland");
    }

    @Test
    void marksASubstitute() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).remarks())
                .isEqualTo("Member of the Althingi of Iceland (substitute in office)");
        assertThat(entities.get(2).remarks()).isEqualTo("Member of the Althingi of Iceland");
    }

    @Test
    void failsOnAnEmptyList() {
        byte[] empty = "<þingmannalisti></þingmannalisti>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> IsAlthingiProvider.parse(empty))
                .isInstanceOf(ListIngestionException.class);
    }
}
