package dev.sieve.ingest.myparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class MyParliamentProviderTest {

    private static String read(String name) throws Exception {
        try (InputStream in = MyParliamentProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return MyParliamentProvider.parse(
                read("/my_parliament_dewan_rakyat_sample.html"),
                read("/my_parliament_dewan_negara_sample.html"));
    }

    @Test
    void shouldReadBothHousesAndLeaveOutTheSecretaryWhenBothPagesAreParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "my-dr-4263",
                        "my-dr-4117",
                        "my-dr-4250",
                        "my-dr-4102",
                        "my-dr-4114",
                        "my-dr-4082",
                        "my-dr-4111",
                        "my-dr-4237",
                        "my-dr-4208",
                        "my-dn-4295",
                        "my-dn-4290",
                        "my-dn-4293",
                        "my-dn-4298",
                        "my-dn-4306",
                        "my-dn-4307");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("MY");
                        });
        assertThat(entities.get(14).programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("MY-DN");
    }

    @Test
    void shouldSplitOffTheHonorificsWhenAMemberHasASeat() throws Exception {
        SanctionedEntity member = sample().get(1);

        assertThat(member.primaryName().fullName()).isEqualTo("Ramli bin Dato' Mohd Nor");
        assertThat(member.primaryName().title()).isEqualTo("YB Dato' Sri Dr.");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the Dewan Rakyat of Malaysia for Cameron Highlands (P078); BN");
    }

    @Test
    void shouldKeepAChineseFamilyNameWhenItFollowsTheHonorific() throws Exception {
        SanctionedEntity member = sample().get(5);

        assertThat(member.primaryName().fullName()).isEqualTo("Lim Guan Eng");
        assertThat(member.primaryName().title()).isEqualTo("YB Tuan");
    }

    @Test
    void shouldReadTheSenatorsTitleAfterTheCommaWhenTheSenateIsParsed() throws Exception {
        SanctionedEntity senator = sample().get(13);

        assertThat(senator.primaryName().fullName()).isEqualTo("Jufitri bin Joha");
        assertThat(senator.primaryName().title()).isEqualTo("YB Senator Dr.");
        assertThat(senator.remarks())
                .isEqualTo(
                        "Senator of Malaysia, selected by State Legislative Assemblies - Negeri"
                                + " Sembilan; PH - PKR");
    }

    @Test
    void shouldFailWhenTheSenatePageHasNoMembers() throws Exception {
        String house = read("/my_parliament_dewan_rakyat_sample.html");

        assertThatThrownBy(() -> MyParliamentProvider.parse(house, "<ul></ul>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
