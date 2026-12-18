package dev.sieve.ingest.jpshugiin;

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

class JpShugiinProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                JpShugiinProviderTest.class.getResourceAsStream("/jp_shugiin_mem_a.htm")) {
            return JpShugiinProvider.parse(
                    List.of(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("jp-hr-e002", "jp-hr-e005", "jp-hr-e015", "jp-hr-e182");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("ASO Taro");
        assertThat(m.primaryName().familyName()).isEqualTo("ASO");
        assertThat(m.primaryName().givenName()).isEqualTo("Taro");
        assertThat(m.nationalities()).containsExactly("JP");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Representatives of Japan for Fukuoka 8th District;"
                                + " party: LDP");
    }

    @Test
    void readsRowsWithoutAClosingLink() throws IOException {
        SanctionedEntity m = sample().get(3);

        assertThat(m.primaryName().fullName()).isEqualTo("SAIJO Masayoshi");
        assertThat(m.remarks()).endsWith("for Kita Kanto Bloc; party: LDP");
    }

    @Test
    void failsOnPagesWithoutMembers() {
        assertThatThrownBy(() -> JpShugiinProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
