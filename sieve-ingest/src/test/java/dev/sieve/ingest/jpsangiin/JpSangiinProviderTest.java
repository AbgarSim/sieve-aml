package dev.sieve.ingest.jpsangiin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class JpSangiinProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                JpSangiinProviderTest.class.getResourceAsStream("/jp_sangiin_members.htm")) {
            return JpSangiinProvider.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsEveryMember() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "jp-hc-5995054", "jp-hc-7014002", "jp-hc-7019003", "jp-hc-7007006");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("ADACHI Masashi");
        assertThat(m.primaryName().familyName()).isEqualTo("ADACHI");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("JP");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the House of Councillors of Japan; group: Liberal Democratic"
                                + " Party and Group of Independents");
    }

    @Test
    void keepsTheLegalNameAsAnAlias() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("ISHIGAKI Noriko");
        assertThat(m.aliases()).extracting(NameInfo::fullName).containsExactly("OGAWA Noriko");
        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.remarks())
                .endsWith(
                        "; group: The Constitutional Democratic Party of Japan and the Independent");
    }

    @Test
    void failsOnAPageWithoutMembers() {
        assertThatThrownBy(() -> JpSangiinProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
