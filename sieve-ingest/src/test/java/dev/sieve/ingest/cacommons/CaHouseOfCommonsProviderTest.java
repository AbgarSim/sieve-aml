package dev.sieve.ingest.cacommons;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CaHouseOfCommonsProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                CaHouseOfCommonsProviderTest.class.getResourceAsStream(
                        "/ca_commons_members_sample.xml")) {
            return CaHouseOfCommonsProvider.parse(in);
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(5);
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity ali = sample().get(4);

        assertThat(ali.id()).isEqualTo("ca-mp-110339");
        assertThat(ali.primaryName().fullName()).isEqualTo("Shafqat Ali");
        assertThat(ali.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hon. Shafqat Ali");
        assertThat(ali.nationalities()).containsExactly("CA");
        assertThat(ali.remarks())
                .isEqualTo(
                        "Member of the House of Commons of Canada for Brampton—Chinguacousy Park"
                                + " (Ontario); caucus: Liberal; since 2025-04-28");
    }

    @Test
    void failsOnAnEmptyExport() {
        assertThatThrownBy(
                        () ->
                                CaHouseOfCommonsProvider.parse(
                                        new ByteArrayInputStream(
                                                "<ArrayOfMemberOfParliament/>"
                                                        .getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(ListIngestionException.class);
    }
}
