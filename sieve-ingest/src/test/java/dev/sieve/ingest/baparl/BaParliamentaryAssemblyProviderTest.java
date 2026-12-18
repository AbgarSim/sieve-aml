package dev.sieve.ingest.baparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class BaParliamentaryAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                BaParliamentaryAssemblyProviderTest.class.getResourceAsStream(
                        "/ba_parliament_page1.html")) {
            String page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return BaParliamentaryAssemblyProvider.parse(List.of(page, page));
        }
    }

    @Test
    void readsEachMemberOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("ba-mp-632", "ba-mp-665", "ba-mp-656");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Mirela Avdić");
        assertThat(m.primaryName().givenName()).isEqualTo("Mirela");
        assertThat(m.primaryName().familyName()).isEqualTo("Avdić");
        assertThat(m.nationalities()).containsExactly("BA");
        assertThat(m.datesOfBirth()).isEmpty();
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of the Parliamentary Assembly of"
                                + " Bosnia and Herzegovina; caucus: Caucus of SDA members; party:"
                                + " Party of Democratic Action; constituency: FBiH / Election Unit"
                                + " 5");
    }

    @Test
    void leavesOutAnEmptyCaucus() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Ilija Cvitanović");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of the Parliamentary Assembly of"
                                + " Bosnia and Herzegovina; party: Croatian Five HDZ 1990, HRS,"
                                + " HNP, HDS and HSS; constituency: FBiH / Election Unit 2");
    }

    @Test
    void keepsANameWithoutAComma() {
        assertThat(BaParliamentaryAssemblyProvider.splitName("Zlatan Begić"))
                .containsExactly("Zlatan Begić", null, null);
    }

    @Test
    void failsOnAPageWithoutMembers() {
        assertThatThrownBy(() -> BaParliamentaryAssemblyProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
