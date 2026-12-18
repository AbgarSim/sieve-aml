package dev.sieve.ingest.usdhs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsUflpaEntityListProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                UsUflpaEntityListProviderTest.class.getResourceAsStream(
                        "/us_uflpa_entity_list.html")) {
            return UsUflpaEntityListProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static SanctionedEntity find(String name) throws IOException {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void readsEveryTable() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(191);
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.EXPORT_CONTROL));
    }

    @Test
    void mergesTheSectionsOfOneEntity() throws IOException {
        SanctionedEntity aksu = find("Aksu Huafu Color Spinning Co., Ltd.");

        assertThat(aksu.id()).startsWith("us-uflpa-");
        assertThat(aksu.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("UFLPA-2(d)(2)(B)(ii)", "UFLPA-2(d)(2)(B)(v)");
        assertThat(aksu.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Aksu Huafu Textiles Co., Ltd",
                        "Akesu Huafu",
                        "Aksu Huafu Dyed Melange Yarn",
                        "Akesu Huafu Melange Yarn Co., Ltd");
    }

    @Test
    void readsAliasesAndFormerNames() throws IOException {
        assertThat(find("Hetian Taida Apparel Co., Ltd").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hetian TEDA Garment");
        assertThat(find("Hoshine Silicon Industry (Shanshan) Co., Ltd and subsidiaries").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hesheng Silicon Industry (Shanshan) Co");
        SanctionedEntity baiyin = find("Baiyin Nonferrous Group Co., Ltd.");
        assertThat(baiyin.aliases())
                .extracting(NameInfo::fullName, NameInfo::nameType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Baiyin Nonferrous", NameType.AKA),
                        org.assertj.core.groups.Tuple.tuple("BNMC", NameType.AKA),
                        org.assertj.core.groups.Tuple.tuple(
                                "Baiyin Nonferrous Metals Company", NameType.FKA));
    }

    @Test
    void dropsOddSpacesFromNames() throws IOException {
        assertThat(find("Xinjiang Goens Energy Technology Co., Ltd.").listedDate())
                .hasToString("2026-08-03T00:00:00Z");
    }

    @Test
    void failsWhenThePageHasNoTables() {
        assertThatThrownBy(() -> UsUflpaEntityListProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
