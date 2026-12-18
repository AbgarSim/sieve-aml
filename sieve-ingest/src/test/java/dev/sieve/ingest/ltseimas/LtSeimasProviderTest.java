package dev.sieve.ingest.ltseimas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LtSeimasProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                LtSeimasProviderTest.class.getResourceAsStream("/lt_seimas_members_sample.xml")) {
            return LtSeimasProvider.parse(in);
        }
    }

    @Test
    void readsEveryMemberOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("lt-mp-79162", "lt-mp-90939", "lt-mp-50482");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Vaida Aleknavičienė");
        assertThat(m.primaryName().familyName()).isEqualTo("Aleknavičienė");
        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.nationalities()).containsExactly("LT");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Seimas of the Republic of Lithuania (Žiemgalos vakarinė"
                                + " (Nr. 46) apygardoje); nominated by: Lietuvos socialdemokratų"
                                + " partija; since 2024-11-14");
        assertThat(sample().get(0).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void notesTheEndOfAMandate() throws IOException {
        assertThat(sample().get(2).remarks()).endsWith("; since 2024-11-14; until 2026-10-13");
    }

    @Test
    void failsOnAnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                LtSeimasProvider.parse(
                                        new ByteArrayInputStream(
                                                "<SeimoInformacija/>"
                                                        .getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(ListIngestionException.class);
    }
}
