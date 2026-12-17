package dev.sieve.ingest.jp;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class JpMetiEndUserListProviderTest {

    /** Pages 1, 2 and 31 of the list of 29 September 2025: rows 1-58 and 822-835. */
    private static List<SanctionedEntity> parse() throws Exception {
        try (InputStream in =
                JpMetiEndUserListProviderTest.class.getResourceAsStream(
                        "/jp_meti_eul_sample.pdf")) {
            return JpMetiEndUserListProvider.parsePdf(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> entities, String name) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadEveryNumberedRow() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities).hasSize(72);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.JP_METI_EUL);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.topics()).containsExactly(RiskTopic.EXPORT_CONTROL);
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldReadCountryAliasesAndConcerns() throws Exception {
        SanctionedEntity qaida = parse().get(0);

        assertThat(qaida.primaryName().fullName()).isEqualTo("Al Qa'ida/Islamic Army");
        assertThat(qaida.addresses().get(0).country()).isEqualTo("Islamic Republic of Afghanistan");
        assertThat(qaida.aliases())
                .extracting(NameInfo::fullName)
                .contains(
                        "Al Qaeda",
                        "The World Islamic Front for Jihad against Jews and Crusaders",
                        "Usama Bin Laden Organisation");
        assertThat(qaida.remarks())
                .isEqualTo(
                        "Concern: biological, chemical, missile, nuclear, conventional weapons.");
    }

    @Test
    void shouldJoinWrappedNamesOnTheLastPage() throws Exception {
        List<SanctionedEntity> entities = parse();
        SanctionedEntity vympel =
                named(
                        entities,
                        "\"Vympel\" State Engineering Design Bureau JSC named after I.I. Toropov");
        SanctionedEntity miass = named(entities, "Zavod \"Miass\"");

        assertThat(vympel.aliases())
                .extracting(NameInfo::fullName)
                .contains(
                        "Vympel NPO",
                        "Tactical Missile Corporation, Joint Stock Company \u201cState Machine"
                                + " Building Design Bureau \u201cVympel\u201d By Name I.I."
                                + " Toropov\u201d");
        assertThat(vympel.remarks()).isEqualTo("Concern: missile, conventional weapons.");
        assertThat(miass.addresses().get(0).country()).isEqualTo("Russian Federation");
        assertThat(miass.aliases()).extracting(NameInfo::fullName).contains("JSC MMZ");
    }

    @Test
    void shouldFindTheListLinkOnThePage() {
        String html =
                "<td><a href=\"/policy/anpo/20250929_2.pdf\">「外国ユーザーリスト」について</a>"
                        + "<a href=\"/policy/anpo/20250929_3.pdf\">リスト本体</a>"
                        + "<a href=\"/policy/anpo/20240927_3.pdf\">リスト本体</a></td>";

        assertThat(
                        JpMetiEndUserListProvider.listLink(
                                html,
                                URI.create("https://www.meti.go.jp/policy/anpo/law09-2.html")))
                .isEqualTo(URI.create("https://www.meti.go.jp/policy/anpo/20250929_3.pdf"));
    }
}
