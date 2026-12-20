package dev.sieve.ingest.beflemish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BeFlemishParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        return BeFlemishParliamentProvider.parse(bytes());
    }

    private static byte[] bytes() throws IOException {
        try (InputStream in =
                BeFlemishParliamentProviderTest.class.getResourceAsStream(
                        "/be_flemish_parliament_sample.xml")) {
            return in.readAllBytes();
        }
    }

    @Test
    void shouldReadEveryMemberWhenParsingTheDistrictLists() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "be-vlp-4383",
                        "be-vlp-4605",
                        "be-vlp-4607",
                        "be-vlp-4658",
                        "be-vlp-3445",
                        "be-vlp-4397",
                        "be-vlp-4619");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.nationalities()).containsExactly("BE");
                        });
    }

    @Test
    void shouldMapNameDistrictGroupAndPhotoWhenReadingAMember() throws Exception {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Gilles Bultinck");
        assertThat(m.primaryName().givenName()).isEqualTo("Gilles");
        assertThat(m.primaryName().familyName()).isEqualTo("Bultinck");
        assertThat(m.remarks())
                .isEqualTo("Member of the Flemish Parliament for Kieskring Antwerpen; group: cd&v");
        assertThat(m.images().get(0).url())
                .isEqualTo("https://docs.vlaamsparlement.be/files/pfile?id=2065040");
    }

    @Test
    void shouldNoteCommunitySenatorsWhenTheFlagIsSet() throws Exception {
        assertThat(sample().get(4).remarks())
                .isEqualTo(
                        "Member of the Flemish Parliament for Kieskring Antwerpen; group: N-VA;"
                                + " community senator");
        assertThat(sample().get(5).remarks()).contains("Kieskring Brussel-Hoofdstad");
    }

    @Test
    void shouldReadEachMemberOnceWhenListedTwice() throws Exception {
        String xml = new String(bytes(), StandardCharsets.UTF_8);
        String doubled = xml.replace("</list>", xml.substring(xml.indexOf("<kieskringlijst>")));

        assertThat(BeFlemishParliamentProvider.parse(doubled.getBytes(StandardCharsets.UTF_8)))
                .hasSize(7);
    }

    @Test
    void shouldFailWhenTheServiceListsNoMembers() {
        assertThatThrownBy(
                        () ->
                                BeFlemishParliamentProvider.parse(
                                        "<list></list>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
        assertThatThrownBy(
                        () ->
                                BeFlemishParliamentProvider.parse(
                                        "<html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
