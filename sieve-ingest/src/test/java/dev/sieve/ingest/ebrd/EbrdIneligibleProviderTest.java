package dev.sieve.ingest.ebrd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class EbrdIneligibleProviderTest {

    // Rows read from the EBRD filter-list endpoint (2026-12-19) in the browser, two pages of 12
    // and 9 rows. The live list had 1,275 rows.
    private static final URI ENDPOINT =
            URI.create("http://localhost/bin/ebrd_dxp/filterlistservlet");
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;

    @BeforeAll
    static void fetchSample() throws Exception {
        entities = fetch(mockClient(null));
        byName =
                entities.stream()
                        .filter(e -> !e.primaryName().fullName().equals("CM-4 LLC Dushanbestroy"))
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    private static List<SanctionedEntity> fetch(HttpClient client) throws Exception {
        return new EbrdIneligibleProvider(
                        ENDPOINT,
                        client,
                        Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC))
                .fetch();
    }

    @SuppressWarnings("unchecked")
    private static HttpClient mockClient(ArgumentCaptor<HttpRequest> requests) throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> first = response(resource("/ebrd_ineligible_sample.json"));
        HttpResponse<byte[]> second = response(resource("/ebrd_ineligible_sample_page2.json"));
        when(client.send(
                        requests == null ? any(HttpRequest.class) : requests.capture(),
                        any(HttpResponse.BodyHandler.class)))
                .thenReturn(first, second, first);
        return client;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(java.net.http.HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = EbrdIneligibleProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<String> aliasNames(String name) {
        return byName.get(name).aliases().stream().map(NameInfo::fullName).toList();
    }

    @Test
    void shouldReadEveryPageAndPostThePageForm() throws Exception {
        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        List<SanctionedEntity> result = fetch(mockClient(requests));

        // Two pages to learn the total and read the rest, then the first page as the download.
        assertThat(requests.getAllValues()).hasSize(3);
        assertThat(requests.getAllValues())
                .allSatisfy(
                        r -> {
                            assertThat(r.method()).isEqualTo("POST");
                            assertThat(r.uri()).isEqualTo(ENDPOINT);
                            assertThat(r.headers().firstValue("User-Agent"))
                                    .hasValue("sieve-aml/1.0");
                            assertThat(r.headers().firstValue("Cookie")).isEmpty();
                        });
        assertThat(result).hasSize(18);
    }

    @Test
    void shouldAskForOnePageOfTheIneligibleEntitiesFolder() {
        assertThat(EbrdIneligibleProvider.form(2))
                .startsWith(
                        "parentPath=%2Fcontent%2Fdam%2Febrd_dxp%2Fcontent-fragments%2Focco%2Fineligible-entities"
                                + "&secondParentPath=&cardType=iecard")
                .contains("&currentPage=2&")
                .endsWith("&IsLoggedIn=false&isAlumni=false&isBeeps=false");
    }

    @Test
    void shouldLeaveOutEndedRowsAndRowsRepeatedWordForWord() {
        // 21 rows: Logitrans appears twice word for word; "Timir" LLP and Construtora OAS LLC
        // (Qatar) ended on 2026-12-15.
        assertThat(entities).hasSize(18);
        assertThat(entities)
                .filteredOn(e -> e.primaryName().fullName().startsWith("Logitrans"))
                .hasSize(1);
        assertThat(byName).doesNotContainKeys("Construtora OAS LLC");
        assertThat(entities)
                .noneMatch(e -> e.primaryName().fullName().contains("Timir"))
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("ebrd-[0-9a-f]{12}");
                            assertThat(e.listSource()).isEqualTo(ListSource.EBRD_INELIGIBLE);
                            assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
                        })
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldKeepTwoRowsForOneFirmWhenPracticesAndPeriodsDiffer() {
        assertThat(entities)
                .filteredOn(e -> e.primaryName().fullName().equals("CM-4 LLC Dushanbestroy"))
                .extracting(SanctionedEntity::listingReasons)
                .containsExactly(
                        List.of("Affiliate of Debarred Entity"), List.of("Fraudulent Practice"));
    }

    @Test
    void shouldReadFirmWithInstitutionPracticesPeriodAndAddress() {
        SanctionedEntity cesa = byName.get("Cesa Tecnología de Guatemala S.A.");

        assertThat(cesa.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(cesa.programs())
                .containsExactly(
                        new SanctionsProgram(
                                "Cross-debarment from Inter-American Development Bank Group",
                                "Cross-debarment from Inter-American Development Bank Group",
                                ListSource.EBRD_INELIGIBLE));
        assertThat(cesa.listingReasons()).containsExactly("Collusive Practice", "Corrupt Practice");
        assertThat(cesa.addresses())
                .containsExactly(
                        new Address(
                                null,
                                null,
                                null,
                                null,
                                "Guatemala",
                                "18 Calle Blvd Los Próceres 24-69 Zona 10. Edificio Empresarial"
                                        + " Zona Pradera Torre IV Nivel 11 Oficina 1107 Guatemala"
                                        + " City Guatemala"));
        assertThat(cesa.nationalities()).isEmpty();
        assertThat(cesa.remarks())
                .isEqualTo(
                        "Ineligible from 2020-07-28 to 2030-07-27\n"
                                + "Notice effective at the EBRD: 2020-12-16\n"
                                + "Prohibited practice: Collusive Practice, Corrupt Practice\n"
                                + "Nationality: Guatemala");
        assertThat(cesa.listedDate()).isEqualTo(Instant.parse("2020-07-28T00:00:00Z"));
    }

    @Test
    void shouldKeepOpenEndedPeriodsAndFallBackToNoticeDate() {
        SanctionedEntity asian = byName.get("Asian Technical Assistance Co., Ltd.");
        assertThat(asian.remarks()).startsWith("Ineligible: Indefinite\n");
        assertThat(asian.listedDate()).isEqualTo(Instant.parse("2022-12-02T00:00:00Z"));

        assertThat(byName.get("Zytron Systems").remarks())
                .startsWith(
                        "Ineligible from 2024-09-24, Ongoing (debarment with conditional"
                                + " release)\n");
    }

    @Test
    void shouldReadIndividualWithTitleAndAlias() {
        SanctionedEntity lee = byName.get("Peter Lee");

        assertThat(lee.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(lee.primaryName().title()).isEqualTo("Mr.");
        assertThat(lee.nationalities()).containsExactly("China");
        assertThat(aliasNames("Peter Lee")).containsExactly("Li Yi");
        assertThat(lee.remarks()).endsWith("Name as published: Mr. Peter Lee (aka Mr. Li Yi)");

        assertThat(byName.get("Denis Bejan").primaryName().title()).isEqualTo("Mr");
        assertThat(byName.get("Ademhan, Abdulhamit").entityType()).isEqualTo(EntityType.INDIVIDUAL);
    }

    @Test
    void shouldTurnNativeScriptSubtitleIntoStrongAlias() {
        assertThat(
                        byName.get(
                                        "Xinjiang Communications Construction Group Shawan Water"
                                                + " Conservancy Engineering Co., Ltd.")
                                .aliases())
                .extracting(NameInfo::fullName, NameInfo::strength, NameInfo::script)
                .containsExactly(tuple("新疆交通建设集团沙湾水利工程有限公司", NameStrength.STRONG, ScriptType.CJK));
        SanctionedEntity logist =
                entities.stream()
                        .filter(e -> e.primaryName().fullName().contains("LOGIST-LVIV-TRANS"))
                        .findFirst()
                        .orElseThrow();
        assertThat(logist.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(tuple("ТОВ \"КОМПАНІЯ ЛОГІСТ-ЛЬВІВ-ТРАНС\"", ScriptType.CYRILLIC));
    }

    @Test
    void shouldReadBracketedAliasesAndDropNotesBranchAndCountry() {
        assertThat(aliasNames("Sunaula Khimti Pvt. Construction Ltd."))
                .containsExactly("M/s Sunaula Khimti");
        assertThat(aliasNames("EGIS WATER AND MARITIME")).isEmpty();
        assertThat(byName.get("EGIS WATER AND MARITIME").remarks())
                .endsWith(
                        "Name as published: EGIS WATER AND MARITIME (but only for its business"
                                + " operations in the Water and Sanitation Sector)");
        assertThat(aliasNames("Pars Tableau Afghanistan")).isEmpty();
    }

    @Test
    void shouldTurnCnpjIntoIdentifierAndSplitNumberedAddresses() {
        SanctionedEntity invepar = byName.get("lnvepar Construtora Ltda - ME");

        assertThat(invepar.identifiers())
                .containsExactly(
                        new Identifier(
                                IdentifierType.REGISTRATION_NUMBER,
                                "20.182.043/0001-42",
                                "Brazil",
                                "CNPJ"));
        assertThat(invepar.aliases()).isEmpty();
        assertThat(invepar.addresses())
                .extracting(Address::fullAddress)
                .containsExactly(
                        "Lot 97. Phase 2 Lethem, Rupunini Region nº9, Essequibo Guyana",
                        "71 Somerset Court, Garden of Eden East Bank Demerara Guyana");
    }

    @Test
    void shouldSkipUnknownAddressAndKeepJurisdictionOfThirdPartyFinding() {
        SanctionedEntity a3 = byName.get("A3 Commerce LLP");

        assertThat(a3.addresses())
                .extracting(Address::fullAddress)
                .containsExactly(
                        "Office 305, No. 56A, Samal-2 District, Almaty 050051, Kazakhstan");
        assertThat(a3.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("Third Party Finding");
        assertThat(a3.listingReasons()).containsExactly("Fraudulent Practice", "Theft");
        assertThat(a3.remarks()).contains("Jurisdiction of judgement: United Kingdom");
    }

    @Test
    void shouldTreatRowWithoutNoticeTypeAsEntity() {
        assertThat(byName.get("CNTIC DC Technical Imp. & Exp. Corporation").entityType())
                .isEqualTo(EntityType.ENTITY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFailWhenAnswerHasNoResultArray() throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> broken = response("{\"items\":[]}".getBytes(StandardCharsets.UTF_8));
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(broken);

        assertThatThrownBy(() -> fetch(client))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("searchResult");
    }
}
