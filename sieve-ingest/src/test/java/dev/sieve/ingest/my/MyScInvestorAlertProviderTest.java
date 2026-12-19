package dev.sieve.ingest.my;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MyScInvestorAlertProviderTest {

    // Entries taken from the $X.PMD data of the SC investor alert page (2026-12-19), read in the
    // browser; the live page held 2,000 entries. Other page data and scripts are left out.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] html;
        try (InputStream in =
                MyScInvestorAlertProviderTest.class.getResourceAsStream(
                        "/my_sc_investor_alert_sample.html")) {
            html = in.readAllBytes();
        }
        entities = provider().parseResponse(html);
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static MyScInvestorAlertProvider provider() {
        return new MyScInvestorAlertProvider(
                URI.create("http://localhost/investor-alert-list"), HttpClient.newHttpClient());
    }

    private static List<String> aliases(String name) {
        return byName.get(name).aliases().stream().map(NameInfo::fullName).toList();
    }

    @Test
    void shouldReadEveryEntryOfTheLargestComponentWithEntryIds() {
        assertThat(entities).hasSize(15);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("my-sc-ial-[0-9a-f-]{36}");
                            assertThat(e.listSource()).isEqualTo(ListSource.MY_SC_INVESTOR_ALERT);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                        });
        assertThat(byName.get("Cygnus").id())
                .isEqualTo("my-sc-ial-38e24e20-42cc-4cdb-a0a7-6a35bf302b34");
    }

    @Test
    void shouldTakeCloneMarkOffNameAndKeepRemarkLines() {
        SanctionedEntity mexem = byName.get("Mexem Trade");

        assertThat(mexem.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(mexem.listingReasons())
                .containsExactly(
                        "Possible clone operating an illegal investment scheme",
                        "Carrying on unlicensed capital market activities of dealing in securities",
                        "Misrepresentation and misuse of SC’s name");
        assertThat(mexem.remarks())
                .isEqualTo(
                        "Potential clone entity: may impersonate a legitimate entity\n"
                                + "Possible clone operating an illegal investment scheme\n"
                                + "Carrying on unlicensed capital market activities of dealing in"
                                + " securities\n"
                                + "Misrepresentation and misuse of SC’s name\n"
                                + "Listed in 2026");
        assertThat(mexem.links())
                .containsExactly(
                        new EntityLink(
                                "https://t.me/+l6HUHt0S9XNiOTU9",
                                "Website or account",
                                LinkKind.WEBSITE,
                                null));
    }

    @Test
    void shouldSplitSlashNamesIntoAliasesAndReadBankAccounts() {
        assertThat(aliases("HarbourVest")).containsExactly("HVPEX");
        assertThat(aliases("TrueFin")).containsExactly("TrueFin Digital Ltd");
        assertThat(aliases("Multiply")).containsExactly("Creador Foundation");
        assertThat(byName.get("HarbourVest").identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.OTHER, "21105200069250", null, "Bank account"),
                        new Identifier(
                                IdentifierType.OTHER, "21105200071590", null, "Bank account"));
        assertThat(byName.get("HarbourVest").links())
                .extracting(EntityLink::url)
                .containsExactly(
                        "https://www.hvppro.com/#/",
                        "https://my-hvp.com/",
                        "https://hvppro.vip",
                        "https://www.aberdenllco.com/#/subPackages/login/login");
    }

    @Test
    void shouldTurnBracketedNotesIntoNumbersPlatformsAndAliases() {
        assertThat(byName.get("Smart Infinite Sdn Bhd").identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER, "1256378-W", "Malaysia", null));
        assertThat(byName.get("Precious Amber International Berhad").identifiers())
                .extracting(Identifier::value)
                .containsExactly("1341933-W");
        assertThat(byName.get("Investssmartsc").remarks()).contains("Platform: Telegram");
        assertThat(byName.get("Investssmartsc").aliases()).isEmpty();
        assertThat(aliases("General Enterprise Management Services")).containsExactly("GEMS");
        assertThat(aliases("Fizzy Had")).containsExactly("Hafiza Binti Had");
    }

    @Test
    void shouldReadPersonWhenPrimaryNameCarriesIdentityCardNumber() {
        // Fictional values: the sample keeps no identity card numbers.
        MyScInvestorAlertProvider.Names names =
                MyScInvestorAlertProvider.names(
                        "Ahmad Bin Contoh \n(NRIC: 800101-01-0001)\n\nContoh Plt \n(LLP0000001-LGN)");

        assertThat(names.names()).containsExactly("Ahmad Bin Contoh", "Contoh Plt");
        assertThat(names.person()).isTrue();
        assertThat(names.identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.NATIONAL_ID, "800101-01-0001", "Malaysia", "NRIC"),
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER,
                                "LLP0000001-LGN",
                                "Malaysia",
                                null));
        assertThat(MyScInvestorAlertProvider.names("Contoh Fund / Ali (IC: 800101015555)").person())
                .isFalse();
    }

    @Test
    void shouldJoinAddressLinesAndSkipMissingAddresses() {
        assertThat(byName.get("Precious Amber International Berhad").addresses())
                .containsExactly(
                        new Address(
                                null,
                                null,
                                null,
                                null,
                                null,
                                "A4-3-6, Level 3, Block A4, Solaris Dutamas, Jalan Dutamas 1, 50480"
                                        + " Kuala Lumpur, Wilayah Persekutuan"));
        assertThat(byName.get("Multiply").addresses()).isEmpty();
        assertThat(byName.get("Cygnus").addresses()).isEmpty();
    }

    @Test
    void shouldLinkFakeCertificateAndMarkDigitalAssetEntries() {
        assertThat(byName.get("UPBMax").links())
                .extracting(EntityLink::kind)
                .containsExactly(LinkKind.WEBSITE, LinkKind.SOURCE_PAGE);
        assertThat(byName.get("Baorui").remarks())
                .endsWith("Listed in 2024\nListed under digital assets");
        assertThat(byName.get("MDEX Market").remarks()).isEqualTo("Listed in 2003");
        assertThat(byName.get("MDEX Market").listingReasons()).isEmpty();
        assertThat(byName.get("200Invest").links()).hasSize(3);
    }

    @Test
    void shouldFailWhenPageHasNoData() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "<html><body>No list</body></html>"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("$X.PMD");
    }
}
