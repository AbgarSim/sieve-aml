package dev.sieve.ingest.aunt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuNtAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                AuNtAssemblyProviderTest.class.getResourceAsStream("/au_nt_assembly_sample.html")) {
            return AuNtAssemblyProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryLinkedMemberWhenThePageIsParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "au-nt-mla-marie-clare-boothby",
                        "au-nt-mla-manuel-brown",
                        "au-nt-mla-robyn-cahill",
                        "au-nt-mla-robyn-jane-lambley",
                        "au-nt-mla-brian-ogallagher",
                        "au-nt-mla-ed-smelt",
                        "au-nt-mla-dheran-young",
                        "au-nt-mla-laurie-zio");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities)
                .allSatisfy(
                        e ->
                                assertThat(e.remarks())
                                        .isEqualTo(
                                                "Member of the Legislative Assembly of the Northern"
                                                        + " Territory"));
    }

    @Test
    void shouldTakeTheTitleAndDropHonoursWhenTheNameCarriesThem() throws Exception {
        SanctionedEntity cahill = sample().get(2);

        assertThat(cahill.primaryName().fullName()).isEqualTo("Robyn Cahill");
        assertThat(cahill.primaryName().title()).isEqualTo("Hon");
        assertThat(cahill.primaryName().familyName()).isEqualTo("Cahill");
        assertThat(sample().get(0).primaryName().givenName()).isEqualTo("Marie-Clare");
    }

    @Test
    void shouldKeepTheApostropheWhenTheFamilyNameHasOne() throws Exception {
        SanctionedEntity member = sample().get(4);

        assertThat(member.primaryName().fullName()).isEqualTo("Brian O’Gallagher");
        assertThat(member.primaryName().familyName()).isEqualTo("O’Gallagher");
        assertThat(member.primaryName().title()).isNull();
    }

    @Test
    void shouldFailWhenThePageLinksNoMember() {
        assertThatThrownBy(
                        () -> AuNtAssemblyProvider.parse("<html><a href=\"/members\">x</a></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
