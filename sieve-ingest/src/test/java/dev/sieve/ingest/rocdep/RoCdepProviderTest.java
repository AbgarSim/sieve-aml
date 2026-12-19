package dev.sieve.ingest.rocdep;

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

class RoCdepProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                RoCdepProviderTest.class.getResourceAsStream("/ro_cdep_sample.html")) {
            return RoCdepProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadOnlyDeputiesInOfficeWhenThePageListsFormerOnes() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ro-cdep-2024-1",
                        "ro-cdep-2024-3",
                        "ro-cdep-2024-4",
                        "ro-cdep-2024-8",
                        "ro-cdep-2024-336",
                        "ro-cdep-2024-334",
                        "ro-cdep-2024-331");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldGiveConstituencyAndGroupWhenTheRowHasThem() throws IOException {
        SanctionedEntity d = sample().get(0);

        assertThat(d.primaryName().fullName()).isEqualTo("Adomnicăi Mirela Elena");
        assertThat(d.nationalities()).containsExactly("RO");
        assertThat(d.remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Romania for constituency 35 /"
                                + " SUCEAVA; group: PSD");
    }

    @Test
    void shouldKeepAttachedMembersAndStartDatesWhenListed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(3).remarks()).endsWith("; group: PSD attached");
        assertThat(entities.get(4).remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Romania for constituency 42 /"
                                + " BUCUREŞTI; group: USR; since 2026-09-23");
    }

    @Test
    void shouldLeaveOutTheConstituencyWhenTheSeatIsAMinoritySeat() throws IOException {
        SanctionedEntity d = sample().get(6);

        assertThat(d.primaryName().fullName()).isEqualTo("Zisopol Dragoş Gabriel");
        assertThat(d.remarks())
                .isEqualTo("Member of the Chamber of Deputies of Romania; group: Minoritati");
    }

    @Test
    void shouldFailWhenThePageHasNoDeputies() {
        assertThatThrownBy(() -> RoCdepProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
