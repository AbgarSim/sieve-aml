package dev.sieve.ingest.czpsp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CzChamberOfDeputiesProviderTest {

    private static String table(String name) throws IOException {
        try (InputStream in =
                CzChamberOfDeputiesProviderTest.class.getResourceAsStream("/cz_psp/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return CzChamberOfDeputiesProvider.parse(
                table("osoby.unl"), table("organy.unl"), table("zarazeni.unl"));
    }

    @Test
    void readsTheMembersOfTheLatestTerm() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("cz-mp-4", "cz-mp-346", "cz-mp-5903", "cz-mp-6184");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Petr Bendl");
        assertThat(m.aliases()).extracting(NameInfo::fullName).containsExactly("Ing. Petr Bendl");
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1966, 1, 24));
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("CZ");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of the Czech Republic (PSP10); Political"
                                + " group Civic Democratic Party; since 2025-10-04");
        assertThat(sample().get(2).gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void notesAMemberWhoLeft() throws IOException {
        assertThat(sample().get(3).remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of the Czech Republic (PSP10); since"
                                + " 2025-10-04; until 2025-11-03");
    }

    @Test
    void failsWithoutATerm() {
        assertThatThrownBy(() -> CzChamberOfDeputiesProvider.parse("", "", ""))
                .isInstanceOf(ListIngestionException.class);
    }
}
