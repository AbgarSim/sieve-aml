package dev.sieve.ingest.lkparl;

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

class LkParliamentProviderTest {

    private static String page() throws IOException {
        try (InputStream in =
                LkParliamentProviderTest.class.getResourceAsStream("/lk_parliament_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return LkParliamentProvider.parse(List.of(page()));
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "lk-mp-3560", "lk-mp-3544", "lk-mp-3618", "lk-mp-3143", "lk-mp-3579");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A.H.M.H. Abayarathna",
                        "A.M.M.M. Rathwaththe",
                        "Aboobucker Athambawa",
                        "Ajith P. Perera",
                        "Ambika Samivel");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("LK"));
    }

    @Test
    void shouldReadOfficePartyAndDistrictWhenAMemberIsAMinister() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().title()).isEqualTo("Prof.");
        assertThat(m.gender()).isNull();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the Parliament of Sri Lanka; Minister of Public Administration,"
                                + " Provincial Councils and Local Government; party: Jathika Jana"
                                + " balawegaya; district: Puttalam");
        assertThat(m.images().get(0).url())
                .isEqualTo(
                        "https://www.parliament.lk/uploads/images/members/profile_images/thumbs/3560.jpg");
    }

    @Test
    void shouldSetFemaleGenderWhenTheTitleIsMrsOrMs() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(1).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(4).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(2).remarks())
                .isEqualTo(
                        "Member of the Parliament of Sri Lanka; party: Jathika Jana balawegaya;"
                                + " district: National List");
    }

    @Test
    void shouldReadTheLastPageWhenTheDirectoryIsPaged() throws IOException {
        assertThat(LkParliamentProvider.lastPage(page())).isEqualTo(29);
    }

    @Test
    void shouldFailWhenThePagesHaveNoMembers() {
        assertThatThrownBy(() -> LkParliamentProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
