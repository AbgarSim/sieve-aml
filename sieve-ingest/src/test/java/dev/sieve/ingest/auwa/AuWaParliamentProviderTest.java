package dev.sieve.ingest.auwa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuWaParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuWaParliamentProviderTest.class.getResourceAsStream(
                        "/au_wa_parliament_sample.html")) {
            return AuWaParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenTheListIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-wa-mp-andric-klara",
                        "au-wa-mp-beazley-hannah",
                        "au-wa-mp-brewer-sandra",
                        "au-wa-mp-buti-antonio-tony",
                        "au-wa-mp-collins-caitlin",
                        "au-wa-mp-krishnan-jagadish-jags",
                        "au-wa-mp-pratt-stephen",
                        "au-wa-mp-zempilas-basil");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldNameTheCouncilRegionWhenTheMemberIsAnMlc() throws Exception {
        SanctionedEntity andric = sample().get(0);

        assertThat(andric.primaryName().fullName()).isEqualTo("Klara Andric");
        assertThat(andric.primaryName().title()).isEqualTo("Hon");
        assertThat(andric.aliases()).isEmpty();
        assertThat(andric.remarks())
                .isEqualTo(
                        "Member of the Western Australian Legislative Council for the Western"
                                + " Australia region; party: ALP");
        assertThat(andric.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("AU-WA-LC");
    }

    @Test
    void shouldAddTheFullGivenNameWhenTheMemberUsesAShortOne() throws Exception {
        SanctionedEntity buti = sample().get(3);

        assertThat(buti.primaryName().fullName()).isEqualTo("Tony Buti");
        assertThat(buti.primaryName().title()).isEqualTo("Hon Dr");
        assertThat(buti.aliases()).extracting(NameInfo::fullName).containsExactly("Antonio Buti");
        assertThat(buti.remarks())
                .isEqualTo(
                        "Member of the Western Australian Legislative Assembly for Armadale; party:"
                                + " ALP; Attorney General; Minister for Corrective Services; Commerce;"
                                + " Tertiary and International Education");
    }

    @Test
    void shouldKeepEveryOfficeLineWhenAMemberHasSeveral() throws Exception {
        SanctionedEntity brewer = sample().get(2);

        assertThat(brewer.remarks())
                .isEqualTo(
                        "Member of the Western Australian Legislative Assembly for Cottesloe; party:"
                                + " LIB; Shadow Treasurer; Shadow Minister for Housing; Women's"
                                + " Interests");
        assertThat(sample().get(6).remarks()).endsWith("; party: ALP; Acting Speaker");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> AuWaParliamentProvider.parse("<table><tr><td>x</td></tr></table>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
