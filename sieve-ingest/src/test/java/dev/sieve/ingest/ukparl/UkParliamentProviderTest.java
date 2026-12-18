package dev.sieve.ingest.ukparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UkParliamentProviderTest {

    private static final UkParliamentProvider PROVIDER =
            new UkParliamentProvider(
                    URI.create("http://localhost/search?IsCurrentMember=true"),
                    HttpClient.newHttpClient());

    // The first eight members of the real search answer (read 2026-12-18).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UkParliamentProviderTest.class.getResourceAsStream("/uk_parliament_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldMapCommonsMember() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).isEqualTo("uk-parl-172");
        assertThat(e.listSource()).isEqualTo(ListSource.UK_PARLIAMENT);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("Diane Abbott");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Rt Hon Diane Abbott MP");
        assertThat(e.gender()).isEqualTo(Gender.FEMALE);
        assertThat(e.remarks())
                .contains("House of Commons")
                .contains("Hackney North and Stoke Newington")
                .contains("Labour");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("1987-06-11T00:00:00Z"));
        assertThat(e.programs()).extracting(SanctionsProgram::code).containsExactly("UK-COMMONS");
        assertThat(e.topics()).containsExactly(RiskTopic.PEP);
    }

    @Test
    void shouldMapPeer() throws Exception {
        SanctionedEntity e = sample().get(5);
        assertThat(e.primaryName().fullName()).isEqualTo("Baroness Adams of Craigielea");
        assertThat(e.remarks()).contains("House of Lords").contains("Life peer");
        assertThat(e.programs()).extracting(SanctionsProgram::code).containsExactly("UK-LORDS");
        assertThat(sample()).hasSize(8);
    }

    @Test
    void shouldFailOnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "{\"items\":[]}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
