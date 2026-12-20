package dev.sieve.ingest.bhnuwab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BhNuwabProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                BhNuwabProviderTest.class.getResourceAsStream("/bh_nuwab_sample.html")) {
            return BhNuwabProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadTheSpeakerAndEveryCardWhenThePageIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "bh-nuwab-speaker",
                        "bh-nuwab-42431",
                        "bh-nuwab-42464",
                        "bh-nuwab-558",
                        "bh-nuwab-42462",
                        "bh-nuwab-42489",
                        "bh-nuwab-577",
                        "bh-nuwab-400",
                        "bh-nuwab-414");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("BH"));
    }

    @Test
    void shouldTakeHonorificsOffTheSpeakerWhenHeHasABlockOfHisOwn() throws Exception {
        SanctionedEntity s = sample().get(0);

        assertThat(s.primaryName().fullName()).isEqualTo("Ahmed bin Salman Al Musallam");
        assertThat(s.remarks())
                .isEqualTo(
                        "Speaker of the Council of Representatives of Bahrain; Member of the Council"
                                + " of Representatives of Bahrain for Muharraq Governorate - Eighth"
                                + " District");
    }

    @Test
    void shouldGiveNameAndDistrictWhenACardIsRead() throws Exception {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Basma Abdulkarim Mubarak");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Council of Representatives of Bahrain for Northern"
                                + " Governorate - Eleventh District");
    }

    @Test
    void shouldUseTheNameOnTheCardWhenThePageSlugNamesSomeoneElse() throws Exception {
        assertThat(sample().get(5).primaryName().fullName())
                .isEqualTo("Abdulwahed Abdulaziz Qarata");
        assertThat(sample().get(8).primaryName().fullName()).isEqualTo("Hesham Ahmed Al Asheeri");
    }

    @Test
    void shouldFailWhenThePageHasNoMemberCards() {
        assertThatThrownBy(() -> BhNuwabProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
