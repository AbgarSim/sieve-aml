package dev.sieve.ingest.phsenate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class PhSenateProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                PhSenateProviderTest.class.getResourceAsStream("/ph_senate_sample.json")) {
            return PhSenateProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldKeepActiveSenatorsOfTheLatestCongressWhenFormerOnesAreListed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "ph-sen-210",
                        "ph-sen-153",
                        "ph-sen-198",
                        "ph-sen-200",
                        "ph-sen-221",
                        "ph-sen-206");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("PH"));
    }

    @Test
    void shouldNameTheOfficeWhenTheSenatorHoldsOne() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.primaryName().fullName()).isEqualTo("Win Gatchalian");
        assertThat(e.aliases()).isEmpty();
        assertThat(e.remarks()).isEqualTo("Senator of the Philippines (Senate President)");
    }

    @Test
    void shouldMakeTheNicknameAnAliasWhenTheNameHasOne() throws Exception {
        SanctionedEntity aquino = sample().get(2);
        SanctionedEntity ejercito = sample().get(3);

        assertThat(aquino.primaryName().fullName()).isEqualTo("Paolo Benigno Aquino IV");
        assertThat(aquino.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bam Aquino IV");
        assertThat(aquino.remarks()).isEqualTo("Senator of the Philippines");
        assertThat(ejercito.primaryName().fullName()).isEqualTo("Joseph Victor G. Ejercito");
        assertThat(ejercito.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("JV Ejercito");
    }

    @Test
    void shouldFailWhenNoSenatorSits() {
        assertThatThrownBy(
                        () ->
                                PhSenateProvider.parse(
                                        new ObjectMapper().readTree("{\"senators\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
