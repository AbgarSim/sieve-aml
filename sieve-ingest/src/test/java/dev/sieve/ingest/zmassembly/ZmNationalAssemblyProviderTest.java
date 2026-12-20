package dev.sieve.ingest.zmassembly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ZmNationalAssemblyProviderTest {

    private static String page(String name) throws Exception {
        try (InputStream in = ZmNationalAssemblyProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return ZmNationalAssemblyProvider.parse(
                List.of(
                        page("/zm_national_assembly_page1.html"),
                        page("/zm_national_assembly_page2.html")));
    }

    @Test
    void shouldReadEveryPageOnceWhenAMemberRepeatsAcrossPages() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "zm-na-9229",
                        "zm-na-13693",
                        "zm-na-13543",
                        "zm-na-7886",
                        "zm-na-9484",
                        "zm-na-411",
                        "zm-na-13596");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("ZM"));
    }

    @Test
    void shouldTidyNamesWhenTheyHoldEntitiesAndExtraSpaces() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities.get(0).primaryName().fullName()).isEqualTo("Clement Andeleki");
        assertThat(entities.get(3).primaryName().fullName()).isEqualTo("Romeo Kang'ombe");
        assertThat(entities.get(5).primaryName().fullName()).isEqualTo("Edgar Sing’ombe");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Member of the National Assembly of Zambia");
    }

    @Test
    void shouldFailWhenNoPageHasMembers() {
        assertThatThrownBy(() -> ZmNationalAssemblyProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
