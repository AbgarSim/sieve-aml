package dev.sieve.ingest.cnnpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CnNpcDeputiesProviderTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = CnNpcDeputiesProviderTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<SanctionedEntity> beijing() throws Exception {
        return CnNpcDeputiesProvider.parse(
                List.of(
                        new CnNpcDeputiesProvider.Page(
                                "北京", resource("/cn_npc_deputies_beijing.html"))));
    }

    @Test
    void shouldReadEveryDelegationLinkWhenParsingTheIndex() throws IOException {
        List<CnNpcDeputiesProvider.Delegation> links =
                CnNpcDeputiesProvider.delegations(resource("/cn_npc_deputies_index.html"));

        assertThat(links).hasSize(35);
        assertThat(links.get(0))
                .isEqualTo(
                        new CnNpcDeputiesProvider.Delegation(
                                "北京", "/npc/c191/dbmd/dbmd14/bjdbtmd14/"));
        assertThat(links.get(34))
                .isEqualTo(
                        new CnNpcDeputiesProvider.Delegation(
                                "解放军和武警部队", "/npc/c191/dbmd/dbmd14/jfjhwjbd14/"));
        assertThat(links)
                .extracting(CnNpcDeputiesProvider.Delegation::delegation)
                .contains("内蒙古", "香港", "澳门", "台湾");
    }

    @Test
    void shouldReadEveryDeputyWhenParsingADelegationPage() throws Exception {
        List<SanctionedEntity> entities = beijing();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly("马一德", "马旭", "王争", "王红", "文献", "刘明群", "何少花", "姚明", "雷军", "管文会");
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).matches("cn-npc-[0-9a-f]{12}"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.topics()).containsExactly(RiskTopic.PEP);
                            assertThat(e.nationalities()).containsExactly("CN");
                            assertThat(e.primaryName().script()).isEqualTo(ScriptType.CJK);
                            assertThat(e.remarks())
                                    .isEqualTo(
                                            "Deputy to the 14th National People's Congress of"
                                                    + " China (第十四届全国人民代表大会代表);"
                                                    + " delegation: 北京");
                        });
    }

    @Test
    void shouldSetFemaleAndDropEthnicityWhenTheNoteHasBoth() throws Exception {
        List<SanctionedEntity> entities = beijing();

        assertThat(entities)
                .extracting(SanctionedEntity::gender)
                .containsExactly(
                        null,
                        null,
                        Gender.FEMALE,
                        Gender.FEMALE,
                        null,
                        Gender.FEMALE,
                        Gender.FEMALE,
                        null,
                        null,
                        Gender.FEMALE);
        assertThat(entities).allSatisfy(e -> assertThat(e.remarks()).doesNotContain("满族", "回族"));
    }

    @Test
    void shouldGiveDifferentIdsWhenTheSameNameSitsInTwoDelegations() throws Exception {
        String page = "<div class=\"nav_bt2\">%s(1名)</div><div class=\"md_zi\">王  争</div>";
        List<SanctionedEntity> entities =
                CnNpcDeputiesProvider.parse(
                        List.of(
                                new CnNpcDeputiesProvider.Page("北京", page.formatted("北京")),
                                new CnNpcDeputiesProvider.Page("天津", page.formatted("天津"))));

        assertThat(entities).hasSize(2);
        assertThat(entities.get(0).id()).isNotEqualTo(entities.get(1).id());
        assertThat(entities.get(0).id()).isEqualTo(beijing().get(2).id());
    }

    @Test
    void shouldFailWhenThePagesNameNoDeputies() {
        assertThatThrownBy(
                        () ->
                                CnNpcDeputiesProvider.parse(
                                        List.of(
                                                new CnNpcDeputiesProvider.Page(
                                                        "北京", "<html></html>"))))
                .isInstanceOf(ListIngestionException.class);
    }
}
