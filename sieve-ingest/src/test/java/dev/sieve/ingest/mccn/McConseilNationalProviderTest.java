package dev.sieve.ingest.mccn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class McConseilNationalProviderTest {

    // Eight of the 24 member cards of the real page (read 2026-12-20), in their three groups;
    // photos removed.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                McConseilNationalProviderTest.class.getResourceAsStream(
                        "/mc_conseil_national_sample.html")) {
            return McConseilNationalProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenThePageListsGroups() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "mc-cn-jade-aureglia",
                        "mc-cn-karen-aliprendi",
                        "mc-cn-thomas-brezzo",
                        "mc-cn-jean-louis-grinda",
                        "mc-cn-marine-grisoul",
                        "mc-cn-regis-bergonzi",
                        "mc-cn-roland-mouflard",
                        "mc-cn-mathilde-le-clerc");
        assertThat(sample()).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldMapNameOfficeAndGroupWhenTheCardIsComplete() throws Exception {
        SanctionedEntity e = sample().get(2);

        assertThat(e.primaryName().fullName()).isEqualTo("Thomas Brezzo");
        assertThat(e.primaryName().givenName()).isEqualTo("Thomas");
        assertThat(e.primaryName().familyName()).isEqualTo("Brezzo");
        assertThat(e.nationalities()).containsExactly("MC");
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the National Council of Monaco; Président du Conseil National;"
                                + " group: L’Union – Union Nationale Monégasque");
    }

    @Test
    void shouldReadTheGenderWhenTheOfficeIsFeminine() throws Exception {
        assertThat(sample().get(0).gender()).isEqualTo(Gender.FEMALE);
        assertThat(sample().get(6).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldDecodeEntitiesWhenTheOfficeHasAnApostrophe() throws Exception {
        SanctionedEntity e = sample().get(5);

        assertThat(e.primaryName().fullName()).isEqualTo("Régis Bergonzi");
        assertThat(e.remarks())
                .contains("Négociation avec l'Union Européenne")
                .endsWith("group: En avant Monaco");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> McConseilNationalProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
