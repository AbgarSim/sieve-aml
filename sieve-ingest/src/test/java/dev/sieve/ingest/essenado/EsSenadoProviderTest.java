package dev.sieve.ingest.essenado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class EsSenadoProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                EsSenadoProviderTest.class.getResourceAsStream("/es_senado_sample.xml")) {
            return EsSenadoProvider.parse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEverySeatWhenTheFileIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(11);
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("es-sen-[0-9a-f]{12}");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("ES");
                        });
    }

    @Test
    void shouldGiveConstituencyWhenTheSenatorWasElected() throws IOException {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("PEDRO MANUEL ROLLÁN OJEDA");
        assertThat(s.primaryName().givenName()).isEqualTo("PEDRO MANUEL");
        assertThat(s.primaryName().familyName()).isEqualTo("ROLLÁN OJEDA");
        assertThat(s.gender()).isEqualTo(Gender.MALE);
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Senate of Spain elected for Madrid; party: PP; since"
                                + " 2023-07-23");
    }

    @Test
    void shouldGiveCommunityWhenTheSenatorWasDesignated() throws IOException {
        SanctionedEntity s = sample().get(3);

        assertThat(s.gender()).isEqualTo(Gender.FEMALE);
        assertThat(s.remarks())
                .isEqualTo(
                        "Member of the Senate of Spain designated by Comunidad de Madrid; party:"
                                + " PP; since 2023-07-13");
    }

    @Test
    void shouldKeepTheSenatorWhenTheSeatNumberIsEmpty() throws IOException {
        SanctionedEntity s = sample().get(10);

        assertThat(s.primaryName().fullName()).isEqualTo("BEATRIZ ARTOLAZABAL ALBENIZ");
        assertThat(s.remarks()).contains("party: EAJ-PNV; since 2026-10-01");
    }

    @Test
    void shouldFailWhenTheFileHasNoSeats() {
        assertThatThrownBy(
                        () ->
                                EsSenadoProvider.parse(
                                        "<hemiciclo><escaños/></hemiciclo>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
