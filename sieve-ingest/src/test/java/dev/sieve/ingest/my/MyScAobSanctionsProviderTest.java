package dev.sieve.ingest.my;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MyScAobSanctionsProviderTest {

    // Six of the page's fourteen yearly tables (2026, 2025, 2020, 2019, 2018 and 2012), trimmed to
    // a few rows each, read in the browser on 2026-12-19; styling attributes taken out. The live
    // page held 64 sanctions.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] html;
        try (InputStream in =
                MyScAobSanctionsProviderTest.class.getResourceAsStream("/my_sc_aob_sample.html")) {
            html = in.readAllBytes();
        }
        entities = provider().parseResponse(html);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(),
                                        Function.identity(),
                                        (a, b) -> a));
    }

    private static MyScAobSanctionsProvider provider() {
        return new MyScAobSanctionsProvider(
                URI.create("http://localhost/aob/aobs-sanctions"), HttpClient.newHttpClient());
    }

    @Test
    void shouldReadEveryRowOfEveryYearTable() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Yeoh Aik Chuan",
                        "Lim Yang Yue",
                        "Lim Eng Hoe",
                        "Ernst & Young PLT",
                        "Kong Tung Sam",
                        "UHY Hacker Young LLP",
                        "RSL PLT",
                        "Muhamad Hafiz Bin Che Yusof",
                        "UHY",
                        "Chan Jee Peng",
                        "Elwyn Tang Boon Hiap",
                        "Sathiea Seelean A/L Manickam",
                        "Tan Poh Ling",
                        "Alvin, Tee Guan Pian",
                        "Liew Tip Chan");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("my-sc-aob-[0-9a-f]{12}");
                            assertThat(e.listSource()).isEqualTo(ListSource.MY_SC_AOB);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        })
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldReadAuditorWithNatureActionAndDate() {
        SanctionedEntity yeoh = byName.get("Yeoh Aik Chuan");

        assertThat(yeoh.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(yeoh.listedDate()).isEqualTo(Instant.parse("2026-01-16T00:00:00Z"));
        assertThat(yeoh.listingReasons())
                .containsExactly(
                        "Breach of Section 31Z(1)(b) of the Securities Commission Malaysia Act 1993"
                                + " (“SCMA”) for failure to comply with the registration conditions"
                                + " imposed by the AOB pursuant to Section 31O(3) of the SCMA.");
        assertThat(yeoh.remarks())
                .isEqualTo(
                        "As published: Yeoh Aik Chuan (“YAC”) of UHY (AF 1411) was the engagement"
                                + " partner for the audit of a public interest entity (“PIE”) for the"
                                + " financial year ended 31 March 2022.\n"
                                + "Action taken: Reprimand pursuant to Section 31Z(2)(b) of the SCMA;"
                                + " and\n"
                                + "Monetary penalty of RM50,000 pursuant to Section 31Z(2)(h) of the"
                                + " SCMA.");
        assertThat(yeoh.aliases()).isEmpty();
        assertThat(yeoh.identifiers()).isEmpty();
    }

    @Test
    void shouldReadFirmWithAobNumberAndShortName() {
        SanctionedEntity ey = byName.get("Ernst & Young PLT");

        assertThat(ey.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(ey.aliases()).extracting(NameInfo::fullName).containsExactly("EY");
        assertThat(ey.identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER,
                                "AF 0039",
                                "Malaysia",
                                "AOB audit firm number"));
        assertThat(byName.get("UHY").aliases()).isEmpty();
        assertThat(byName.get("UHY Hacker Young LLP").entityType()).isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldKeepLaterFirmNameAsAlias() {
        assertThat(byName.get("RSL PLT").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("LTTH PLT");
    }

    @Test
    void shouldTellPeopleFromFirmsWhateverWordsJoinNameToFirm() {
        assertThat(
                        List.of(
                                "Chan Jee Peng",
                                "Tan Poh Ling",
                                "Alvin, Tee Guan Pian",
                                "Liew Tip Chan",
                                "Muhamad Hafiz Bin Che Yusof",
                                "Sathiea Seelean A/L Manickam"))
                .allSatisfy(
                        n ->
                                assertThat(byName.get(n).entityType())
                                        .isEqualTo(EntityType.INDIVIDUAL));
        assertThat(MyScAobSanctionsProvider.party("Jamal, Amin & Partners (“JAP”)"))
                .isEqualTo(
                        new MyScAobSanctionsProvider.Party(
                                "Jamal, Amin & Partners", false, List.of("JAP"), List.of()));
        assertThat(
                        MyScAobSanctionsProvider.party(
                                        "Adam Selamat bin Musa Partner of Adam & Co who was the"
                                                + " engagement partner")
                                .name())
                .isEqualTo("Adam Selamat bin Musa");
    }

    @Test
    void shouldCarrySharedDateToRowsBelow() {
        assertThat(byName.get("Chan Jee Peng").listedDate())
                .isEqualTo(Instant.parse("2019-04-05T00:00:00Z"));
        assertThat(byName.get("Tan Poh Ling").listedDate())
                .isEqualTo(Instant.parse("2018-01-09T00:00:00Z"));
        assertThat(byName.get("Lim Eng Hoe").listedDate())
                .isEqualTo(Instant.parse("2025-01-15T00:00:00Z"));
    }

    @Test
    void shouldFailWhenPageHasNoSanctionsTable() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "<html><table><tr><td>x</td></tr></table></html>"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
