package dev.sieve.ingest.kyparl;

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

class KyParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                KyParliamentProviderTest.class.getResourceAsStream("/ky_parliament_sample.html")) {
            return KyParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadMemberBlocksOnlyWhenThePageAlsoHasOlderCards() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(9);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Katherine Ebanks-Wilks");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("ky-mp-");
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("KY");
                        });
    }

    @Test
    void shouldMapOfficeConstituencyAndPhotoWhenReadingAMember() throws Exception {
        SanctionedEntity premier = sample().get(1);

        assertThat(premier.id()).isEqualTo("ky-mp-27270");
        assertThat(premier.primaryName().fullName()).isEqualTo("André M. Ebanks");
        assertThat(premier.remarks())
                .isEqualTo(
                        "Parliament of the Cayman Islands: Premier and Minister for Financial"
                                + " Services and Commerce; constituency: West Bay South");
        assertThat(premier.images().get(0).url())
                .isEqualTo(
                        "https://parliament.ky/wp-content/uploads/2025/05/DSC00575-Edit-scaled-e1786721117160.jpg");
        assertThat(premier.images().get(0).pageUrl())
                .isEqualTo("https://parliament.ky/members/hon-andre-ebanks-mp/");
        assertThat(sample().get(0).remarks())
                .isEqualTo("Parliament of the Cayman Islands: Speaker");
    }

    @Test
    void shouldSetGenderWhenTheNameIsStyledMrMrsOrMs() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Julie J. T. Hunter");
        assertThat(entities.get(5).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(6).gender()).isEqualTo(Gender.FEMALE);
        assertThat(entities.get(8).gender()).isEqualTo(Gender.MALE);
        assertThat(entities.get(1).gender()).isNull();
    }

    @Test
    void shouldRemoveStylesAndPostNominalsWhenCleaningNames() {
        assertThat(KyParliamentProvider.name("Mr. Dwayne S. Seymour CCI, JP, MP"))
                .isEqualTo("Dwayne S. Seymour");
        assertThat(KyParliamentProvider.name("Ms. Heather D. Bodden, OCI, Cert., Hon. MP"))
                .isEqualTo("Heather D. Bodden");
        assertThat(KyParliamentProvider.name("Mr. A. Royston (Roy) Tatum, Cert. Hon., JP, MP"))
                .isEqualTo("A. Royston Tatum");
        assertThat(KyParliamentProvider.name("Hon. Johany S. (Jay) Ebanks"))
                .isEqualTo("Johany S. Ebanks");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> KyParliamentProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
