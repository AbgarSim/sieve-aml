package dev.sieve.ingest.debt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeBundestagProviderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                DeBundestagProviderTest.class.getResourceAsStream(
                        "/de_mdb_stammdaten_sample.xml")) {
            return DeBundestagProvider.parse(in, TODAY);
        }
    }

    @Test
    void keepsSittingAndRecentMembersOnly() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("de-mdb-11009001", "de-mdb-11009002");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASittingMember() throws IOException {
        SanctionedEntity anna = sample().get(0);

        assertThat(anna.primaryName().fullName()).isEqualTo("Anna von Beispiel");
        assertThat(anna.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Dr. Anna von Beispiel");
        assertThat(anna.datesOfBirth()).containsExactly(LocalDate.of(1975, 4, 3));
        assertThat(anna.placesOfBirth()).containsExactly("Köln");
        assertThat(anna.gender()).isEqualTo(Gender.FEMALE);
        assertThat(anna.nationalities()).containsExactly("DE");
        assertThat(anna.remarks())
                .isEqualTo(
                        "Member of the German Bundestag (21. Wahlperiode); Direktwahl; party: SPD");
    }

    @Test
    void marksAFormerMember() throws IOException {
        SanctionedEntity bernd = sample().get(1);

        assertThat(bernd.remarks())
                .startsWith(
                        "Former member of the German Bundestag (20. Wahlperiode, until 2025-03-24)");
        assertThat(bernd.gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void failsWithoutMembers() {
        assertThatThrownBy(
                        () ->
                                DeBundestagProvider.parse(
                                        new ByteArrayInputStream(
                                                "<DOCUMENT></DOCUMENT>"
                                                        .getBytes(StandardCharsets.UTF_8)),
                                        TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
