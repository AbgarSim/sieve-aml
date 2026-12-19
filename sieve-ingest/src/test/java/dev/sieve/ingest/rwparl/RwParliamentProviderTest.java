package dev.sieve.ingest.rwparl;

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

class RwParliamentProviderTest {

    private static String page() throws IOException {
        try (InputStream in =
                RwParliamentProviderTest.class.getResourceAsStream("/rw_parliament_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws IOException {
        return RwParliamentProvider.parse(page(), List.of());
    }

    @Test
    void shouldReadSenatorsAndDeputiesWhenParsingTheSample() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "rw-mp-kalinda-francois-xavier",
                        "rw-mp-bideri-john-bonds",
                        "rw-mp-gasana-alfred",
                        "rw-mp-uwera-pelagie",
                        "rw-mp-kazarwa-gertrude",
                        "rw-mp-ayinkamiye-speciose",
                        "rw-mp-bakundufite-christine",
                        "rw-mp-bitunguramye-diogene");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("RW"));
    }

    @Test
    void shouldReadChamberAndPositionWhenAMemberIsInTheBureau() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Kalinda François-Xavier");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Member of the Senate of Rwanda; The President of the Senate");
        assertThat(entities.get(0).gender()).isNull();
        assertThat(entities.get(4).primaryName().fullName()).isEqualTo("KAZARWA Gertrude");
        assertThat(entities.get(4).remarks())
                .isEqualTo(
                        "Member of the Chamber of Deputies of Rwanda; Speaker of the Chamber of"
                                + " Deputies");
    }

    @Test
    void shouldReadGenderAndPhotoWhenAMemberIsInTheGrid() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.primaryName().fullName()).isEqualTo("Uwera Pélagie");
        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.remarks())
                .isEqualTo("Member of the Senate of Rwanda; Deputy Chairperson of a committee");
        assertThat(m.images().get(0).url())
                .startsWith("https://www.parliament.gov.rw/fileadmin/parliament/members/senate/");
        assertThat(sample().get(7).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void shouldFindTheLoadMoreLinkWhenTheGridDoesNotFit() throws IOException {
        List<String> links = RwParliamentProvider.loadMoreLinks(page());

        assertThat(links).hasSize(1);
        assertThat(links.get(0))
                .startsWith("/parliament/members?tx_parliament_memberlist%5Baction%5D=list&")
                .contains("deputiesPage%5D=2&");
        assertThat(RwParliamentProvider.chamberOf(links.get(0))).isEqualTo("Chamber of Deputies");
    }

    @Test
    void shouldReadMoreDeputiesWhenALoadMorePageIsGiven() throws IOException {
        String more =
                "<article class=\"flex\" data-member-name=\"Hon. Example Member\""
                        + " data-member-gender=\"male\"><span class=\"text-parliament-text-gray"
                        + " font-light\">Member of a committee</span><a"
                        + " href=\"/members-details/hon-example-member\">View Profile</a>"
                        + "</article>";
        List<SanctionedEntity> entities =
                RwParliamentProvider.parse(
                        page(), List.<String[]>of(new String[] {"Chamber of Deputies", more}));

        assertThat(entities).hasSize(9);
        assertThat(entities.get(8).remarks())
                .isEqualTo("Member of the Chamber of Deputies of Rwanda; Member of a committee");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> RwParliamentProvider.parse("<html></html>", List.of()))
                .isInstanceOf(ListIngestionException.class);
    }
}
