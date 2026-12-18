package dev.sieve.ingest.kenaassembly;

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

class KeNationalAssemblyProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                KeNationalAssemblyProviderTest.class.getResourceAsStream(
                        "/ke_national_assembly_page0.html")) {
            String page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return KeNationalAssemblyProvider.parse(List.of(page, page));
        }
    }

    @Test
    void readsNamedMembersOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(9);
        assertThat(entities.get(0).id()).isEqualTo("ke-mp-hon-kingola-patrick-makau-cbs");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsAMember() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("BENJAMIN GATHIRU MEJJADONK");
        assertThat(m.primaryName().givenName()).isEqualTo("BENJAMIN GATHIRU");
        assertThat(m.primaryName().familyName()).isEqualTo("MEJJADONK");
        assertThat(m.nationalities()).containsExactly("KE");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Kenya (elected); constituency:"
                                + " EMBAKASI CENTRAL; county: NAIROBI; party: UDA");
    }

    @Test
    void dropsTitlesAndHonours() {
        assertThat(
                        KeNationalAssemblyProvider.splitName(
                                "HON. (DR.) AMOLLO PAUL OTIENDE, CS, CBS")[0])
                .isEqualTo("AMOLLO PAUL OTIENDE");
        assertThat(KeNationalAssemblyProvider.splitName("HON KING'OLA PATRICK MAKAU, CBS")[0])
                .isEqualTo("KING'OLA PATRICK MAKAU");
        assertThat(KeNationalAssemblyProvider.splitName("HON. (AMB.) LANGAT BENJAMIN KIPKIRUI")[0])
                .isEqualTo("LANGAT BENJAMIN KIPKIRUI");
    }

    @Test
    void readsNominatedMembers() throws IOException {
        SanctionedEntity m = sample().get(5);

        assertThat(m.primaryName().fullName()).isEqualTo("JACKSON KIPKEMOI KOSGEI");
        assertThat(m.remarks())
                .isEqualTo("Member of the National Assembly of Kenya (nominated); party: UDA");
    }

    @Test
    void failsOnAPageWithoutMembers() {
        assertThatThrownBy(() -> KeNationalAssemblyProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
