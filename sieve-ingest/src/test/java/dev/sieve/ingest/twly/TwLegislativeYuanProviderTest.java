package dev.sieve.ingest.twly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class TwLegislativeYuanProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                TwLegislativeYuanProviderTest.class.getResourceAsStream(
                        "/tw_legislative_yuan_sample.json")) {
            return TwLegislativeYuanProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void keepsOnlyTheLatestTerm() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("tw-ly-110001", "tw-ly-110049", "tw-ly-110075", "tw-ly-110002");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("TING Hsueh-Chung");
        assertThat(m.aliases()).extracting(NameInfo::fullName).containsExactly("丁學忠");
        assertThat(m.aliases()).extracting(NameInfo::script).containsExactly(ScriptType.CJK);
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("TW");
        assertThat(m.remarks())
                .isEqualTo("Member of the Legislative Yuan of Taiwan (term 11); party: Kuomintang");
    }

    @Test
    void keepsAMemberWhoLeftWithTheDate() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Legislative Yuan of Taiwan (term 11); party: Taiwan"
                                + " People's Party; left 2026-02-01");
    }

    @Test
    void cleansFullWidthCommas() throws IOException {
        assertThat(sample().get(3).primaryName().fullName()).isEqualTo("NIU Hsu-Ting");
    }

    @Test
    void failsOnAnEmptyList() throws IOException {
        assertThatThrownBy(
                        () ->
                                TwLegislativeYuanProvider.parse(
                                        new ObjectMapper().readTree("{\"jsonList\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
