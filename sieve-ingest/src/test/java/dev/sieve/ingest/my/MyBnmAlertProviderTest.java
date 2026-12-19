package dev.sieve.ingest.my;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class MyBnmAlertProviderTest {

    private static final MyBnmAlertProvider PROVIDER =
            new MyBnmAlertProvider(
                    URI.create("http://localhost/render"), HttpClient.newHttpClient());

    // Ten rows of the real data-table answer (read 2026-12-19), with some website lists shortened
    // and the sort keys and plain-text copies of the cells left out.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                MyBnmAlertProviderTest.class.getResourceAsStream("/my_bnm_alert_sample.json")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity byId(List<SanctionedEntity> all, String id) {
        return all.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldReadEveryRowAndCollectingAgentWhenSampleIsParsed() throws Exception {
        List<SanctionedEntity> all = sample();

        assertThat(all).hasSize(17);
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .startsWith(
                        "Advisonomics Group 124",
                        "Apex Business MIDF 161",
                        "Wallstreet stocks list",
                        "Wan Azlan",
                        "(AAA) Labur Saham Syariah",
                        "OctaFX",
                        "Gavann Entertainment Sdn. Bhd.");
        assertThat(all)
                .allSatisfy(e -> assertThat(e.listSource()).isEqualTo(ListSource.MY_BNM_ALERT));
        assertThat(all).allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
        assertThat(all)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY));
    }

    @Test
    void shouldMapRowWhenItHasOneNameAndAWebsite() throws Exception {
        SanctionedEntity e = byId(sample(), "my-bnm-advisonomics-group-124");

        assertThat(e.aliases()).isEmpty();
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-08-03T00:00:00Z"));
        assertThat(e.programs()).extracting(p -> p.code()).containsExactly("MY-BNM-FCA");
        assertThat(e.links())
                .containsExactly(
                        new EntityLink(
                                "https://www.bnm.gov.my/financial-consumers/financial-consumer-alert-list/advisonomics-group-124/",
                                "BNM alert list entry",
                                LinkKind.SOURCE_PAGE,
                                java.time.LocalDate.of(2026, 8, 3)),
                        new EntityLink(
                                "https://chat.whatsapp.com/LaFaE2GuPieEyo4P4oSArx?mode=gi_t",
                                "WhatsApp",
                                LinkKind.WEBSITE,
                                null));
        assertThat(e.remarks())
                .isEqualTo(
                        "Websites and accounts:"
                                + " https://chat.whatsapp.com/LaFaE2GuPieEyo4P4oSArx?mode=gi_t");
    }

    @Test
    void shouldMakeAliasesAndDropCloneMarkWhenCellHasSeveralNames() throws Exception {
        List<SanctionedEntity> all = sample();

        SanctionedEntity wallstreet = byId(all, "my-bnm-wallstreet-stocks-list-646-fxpro-global");
        assertThat(wallstreet.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("646 FxPro Global");
        assertThat(wallstreet.remarks()).startsWith("Potential clone entity");

        SanctionedEntity wan = byId(all, "my-bnm-wan-azlan-moomoo-securities");
        assertThat(wan.primaryName().fullName()).isEqualTo("Wan Azlan");
        assertThat(wan.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Moomoo Securities");

        SanctionedEntity i3 = byId(all, "my-bnm-i3-investori3-trust-holdings");
        assertThat(i3.primaryName().fullName()).isEqualTo("I3 Investor/I3 Trust Holdings");
        assertThat(i3.remarks()).startsWith("Potential clone entity");
        assertThat(i3.links()).hasSize(1);
    }

    @Test
    void shouldKeepNotRelatedNoteInRemarksWhenNameCarriesIt() throws Exception {
        List<SanctionedEntity> all = sample();

        SanctionedEntity aaa =
                byId(
                        all,
                        "my-bnm-aaa-labur-saham-syariah-aaa-asri-ahmad-academy-salam-mohd-asri-ahmad-smaa");
        assertThat(aaa.primaryName().fullName()).isEqualTo("(AAA) Labur Saham Syariah");
        assertThat(aaa.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("(AAA) Asri Ahmad Academy", "Salam Mohd Asri Ahmad (SMAA)");
        assertThat(aaa.remarks()).startsWith("Not related to Asri Ahmad Academy Sdn Bhd");
        assertThat(aaa.links())
                .extracting(EntityLink::url)
                .contains("https://www.facebook.com/profile.phpid=61554004477290&mibextid=9R9pXO");

        SanctionedEntity hsbc = byId(all, "my-bnm-hsbc-bank-investment");
        assertThat(hsbc.primaryName().fullName()).isEqualTo("HSBC Bank Investment");
        assertThat(hsbc.remarks()).startsWith("Not related to HSBC Bank Malaysia Berhad");
        assertThat(hsbc.links()).filteredOn(l -> l.kind() == LinkKind.WEBSITE).hasSize(3);
    }

    @Test
    void shouldLinkCollectingAgentsToTheirPrincipalWhenRowNamesThem() throws Exception {
        List<SanctionedEntity> all = sample();

        SanctionedEntity octa = byId(all, "my-bnm-octafx");
        assertThat(octa.aliases()).isEmpty();
        assertThat(octa.links())
                .filteredOn(l -> l.kind() == LinkKind.WEBSITE)
                .extracting(EntityLink::title)
                .containsExactly("Website", "Website", "Telegram", "X (Twitter)");

        SanctionedEntity agent = byId(all, "my-bnm-octafx-wan-energy-solution-m-sdn-bhd");
        assertThat(agent.primaryName().fullName()).isEqualTo("Wan Energy Solution (M) Sdn. Bhd.");
        assertThat(agent.remarks()).isEqualTo("Collecting agent of OctaFX");
        assertThat(agent.relations()).hasSize(1);
        assertThat(agent.relations().get(0).type()).isEqualTo(RelationType.ASSOCIATE);
        assertThat(agent.relations().get(0).targetId()).isEqualTo("my-bnm-octafx");
        assertThat(all).filteredOn(e -> e.id().startsWith("my-bnm-octafx-")).hasSize(7);
    }

    @Test
    void shouldReadOldDateWhenRowHasNoWebsites() throws Exception {
        SanctionedEntity gold = byId(sample(), "my-bnm-the-gold-guarantee");

        assertThat(gold.listedDate()).isEqualTo(Instant.parse("2012-11-29T00:00:00Z"));
        assertThat(gold.remarks()).isEmpty();
        assertThat(gold.links()).extracting(EntityLink::kind).containsExactly(LinkKind.SOURCE_PAGE);
    }

    @Test
    void shouldFailWhenAnswerHoldsNoRows() {
        byte[] empty =
                "{\"isSuccess\":true,\"data\":{\"rows\":[]}}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> PROVIDER.parseResponse(empty))
                .isInstanceOf(ListIngestionException.class);
    }
}
