package dev.sieve.ingest.debfv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeBfvBannedOrganisationsProviderTest {

    // The real table of the BfV page (read 2026-12-20), all twelve rows; pictures after the first
    // row are cut down to empty figures.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                DeBfvBannedOrganisationsProviderTest.class.getResourceAsStream(
                        "/de_bfv_banned_orgs_sample.html")) {
            return DeBfvBannedOrganisationsProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldReadEveryBanWhenThePageHasTheTable() throws Exception {
        assertThat(sample())
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Samidoun – Palestinian Prisoner Solidarity Network",
                        "Volksfront für die Befreiung Palästinas",
                        "Mezopotamien Verlag und Vertrieb GmbH",
                        "MİR Multimedia GmbH",
                        "Mesopotamia Broadcast A/S",
                        "VIKO Fernseh Produktion GmbH",
                        "Revolutionäre Volksbefreiungspartei-Front",
                        "Türkische Volksbefreiungspartei/-Front",
                        "Kurdistan Informationsbüro",
                        "Arbeiterpartei Kurdistans",
                        "Freiheits- und Demokratiekongress Kurdistans",
                        "Kongress der kurdischen demokratischen Gesellschaften in Europa");
        assertThat(sample())
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.listSource()).isEqualTo(ListSource.DE_BFV_BANNED_ORGS);
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                            assertThat(e.id()).startsWith("de-bfv-");
                        });
    }

    @Test
    void shouldReadAliasesDateAndGroundsWhenTheRowIsComplete() throws Exception {
        SanctionedEntity e = sample().get(0);

        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Samidoun Deutschland",
                        "HIRAK – Palestinian Youth Mobilization Jugendbewegung (Germany)",
                        "Hirak e.V.");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2023-11-02T00:00:00Z"));
        assertThat(e.listingReasons())
                .hasSize(4)
                .first()
                .isEqualTo("Verstoß gegen den Gedanken der Völkerverständigung.");
        assertThat(e.remarks()).contains("Vollzug des Verbots: 2023-11-02");
    }

    @Test
    void shouldKeepTheAbbreviationAsAliasWhenItFollowsTheName() throws Exception {
        assertThat(sample().get(9).aliases()).extracting(NameInfo::fullName).containsExactly("PKK");
        assertThat(sample().get(7).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("THKP/-C");
    }

    @Test
    void shouldReadTheSymbolBanDateWhenOnlySymbolsAreBanned() throws Exception {
        SanctionedEntity e = sample().get(1);

        assertThat(e.listedDate()).isEqualTo(Instant.parse("2021-02-05T00:00:00Z"));
        assertThat(e.listingReasons()).isEmpty();
        assertThat(e.remarks()).contains("Durchführungsverordnung (EU) 2021/138");
    }

    @Test
    void shouldReadEveryRenamingWhenACellListsSeveral() throws Exception {
        assertThat(sample().get(10).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "KADEK",
                        "Volkskongress Kurdistans",
                        "KONGRA GEL",
                        "Gemeinschaft der Kommunen in Kurdistan",
                        "KKK",
                        "Union der Gemeinschaften Kurdistans",
                        "KCK");
    }

    @Test
    void shouldFailWhenThePageHasNoTable() {
        assertThatThrownBy(() -> DeBfvBannedOrganisationsProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldGiveDistinctIdsWhenPrimaryNamesDiffer() throws Exception {
        assertThat(sample()).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }
}
