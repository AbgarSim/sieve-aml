package dev.sieve.ingest.auact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuActAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuActAssemblyProviderTest.class.getResourceAsStream(
                        "/au_act_assembly_sample.html")) {
            return AuActAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryMemberWhenTheTableIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-act-mla-barr",
                        "au-act-mla-barry",
                        "au-act-mla-cheyne",
                        "au-act-mla-lee",
                        "au-act-mla-pettersson",
                        "au-act-mla-stephen-smith",
                        "au-act-mla-vassarotti",
                        "au-act-mla-werner-gibbings");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldKeepTheOfficeWhenItIsBelowTheName() throws Exception {
        SanctionedEntity barr = sample().get(0);

        assertThat(barr.primaryName().fullName()).isEqualTo("Andrew Barr");
        assertThat(barr.primaryName().givenName()).isEqualTo("Andrew");
        assertThat(barr.primaryName().familyName()).isEqualTo("Barr");
        assertThat(barr.remarks())
                .isEqualTo(
                        "Member of the ACT Legislative Assembly for Kurrajong; party: Labor; Chief"
                                + " Minister");
        assertThat(sample().get(5).remarks()).endsWith("; Deputy Chief Minister");
    }

    @Test
    void shouldReadTheFamilyNameWhenItIsHyphenatedOrInPlainBold() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(5).primaryName().familyName()).isEqualTo("Stephen-Smith");
        assertThat(entities.get(6).primaryName().familyName()).isEqualTo("Vassarotti");
        assertThat(entities.get(6).remarks())
                .isEqualTo("Member of the ACT Legislative Assembly for Kurrajong; party: Green");
        assertThat(entities.get(4).primaryName().fullName()).isEqualTo("Michael Pettersson");
        assertThat(entities.get(1).remarks())
                .isEqualTo(
                        "Member of the ACT Legislative Assembly for Ginninderra; party: Liberal");
    }

    @Test
    void shouldFailWhenThePageHasNoMembers() {
        assertThatThrownBy(() -> AuActAssemblyProvider.parse("<html><table></table></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
