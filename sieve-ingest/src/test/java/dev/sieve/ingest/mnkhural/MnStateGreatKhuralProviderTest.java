package dev.sieve.ingest.mnkhural;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityImage;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class MnStateGreatKhuralProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MnStateGreatKhuralProviderTest.class.getResourceAsStream(
                        "/mn_parliament_sample.json")) {
            return MnStateGreatKhuralProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("mn-mp-1", "mn-mp-2", "mn-mp-3", "mn-mp-28", "mn-mp-46");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("MN");
                        });
    }

    @Test
    void shouldMapAMemberWhenTheMemberHoldsNoOffice() throws Exception {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Алтангэрэл Оюунсайхан");
        assertThat(m.primaryName().givenName()).isEqualTo("Алтангэрэл");
        assertThat(m.primaryName().familyName()).isEqualTo("Оюунсайхан");
        assertThat(m.primaryName().script()).isEqualTo(ScriptType.CYRILLIC);
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the State Great Khural of Mongolia; party: Ардчилсан нам;"
                                + " since 2024-07-02");
        assertThat(m.images())
                .extracting(EntityImage::url)
                .containsExactly(
                        "https://parliament.mn/uploads/parliament_members/profile/2_altangerel.jpg");
    }

    @Test
    void shouldKeepTheParliamentOfficeWhenTheMemberIsChairOrViceChair() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).remarks())
                .isEqualTo(
                        "Member of the State Great Khural of Mongolia; office: Дарга;"
                                + " party: Монгол Ардын нам; since 2024-07-02");
        assertThat(entities.get(3).remarks()).contains("; office: Дэд дарга;");
    }

    @Test
    void shouldFailWhenTheAnswerHasNoMembers() {
        assertThatThrownBy(
                        () ->
                                MnStateGreatKhuralProvider.parse(
                                        new ObjectMapper().readTree("{\"members\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
