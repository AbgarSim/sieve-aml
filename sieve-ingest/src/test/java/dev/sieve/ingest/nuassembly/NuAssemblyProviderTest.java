package dev.sieve.ingest.nuassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class NuAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                NuAssemblyProviderTest.class.getResourceAsStream("/nu_assembly_sample.html")) {
            return NuAssemblyProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadMembersAndTheSpeakerWhenThePageListsThem() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(7);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "nu-mp-dalton-tagelagi",
                        "nu-mp-tutuli-heka",
                        "nu-mp-tofua-puletama",
                        "nu-mp-esa-mona-ainu-u",
                        "nu-mp-robert-bj-rex",
                        "nu-mp-sonya-manogitaumaife-talagi",
                        "nu-mp-billy-talagi");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("NU");
                        });
    }

    @Test
    void shouldRemoveTheStyleAndGiveTheSeatWhenReadingAMember() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Dalton Tagelagi");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Member of the Niue Assembly; constituency: Alofi South");
        assertThat(entities.get(0).images().get(0).url())
                .isEqualTo(
                        "https://www.gov.nu/media/pages/government/ffe88a3966-1764013107/hon-dalton-tagelagi-prime.jpg");
        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("Esa Mona Ainu'u");
        assertThat(entities.get(4).remarks())
                .isEqualTo("Member of the Niue Assembly (common roll)");
    }

    @Test
    void shouldAddTheSpeakerWhenThePageNamesOne() throws Exception {
        SanctionedEntity speaker = sample().get(6);

        assertThat(speaker.primaryName().fullName()).isEqualTo("Billy Talagi");
        assertThat(speaker.remarks()).isEqualTo("Speaker of the Niue Assembly");
        assertThat(speaker.images()).isEmpty();
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> NuAssemblyProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
