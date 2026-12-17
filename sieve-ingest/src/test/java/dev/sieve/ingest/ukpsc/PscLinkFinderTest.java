package dev.sieve.ingest.ukpsc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.ingest.ukpsc.PscLinkFinder.Link;
import java.io.BufferedReader;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PscLinkFinderTest {

    private static PscLinkFinder finder() throws Exception {
        PscLinkFinder finder = new PscLinkFinder(PscTestData.listed());
        finder.readAll(
                new BufferedReader(new StringReader(String.join("\n", PscTestData.register()))));
        return finder;
    }

    private static Map<String, List<Link>> found() throws Exception {
        return finder().controlled();
    }

    @Test
    void shouldCollectEveryCurrentOwnerOfAListedCompanyWithoutPersonalDetails() throws Exception {
        Map<String, List<PscOwner>> owners = finder().owners();

        assertThat(owners).containsOnlyKeys("00123456");
        assertThat(owners.get("00123456"))
                .extracting(PscOwner::kind, PscOwner::name, PscOwner::country, PscOwner::control)
                .containsExactly(
                        tuple(
                                "company",
                                "Petrovsky Capital Limited",
                                "United Kingdom",
                                "75% or more of shares"),
                        tuple("person", "Maria LINDQVIST", "Cyprus", "more than 25% of shares"),
                        tuple("protected", null, null, "details withheld by Companies House"));
        assertThat(owners.get("00123456").get(2).id()).isEqualTo("psc-ss1");
    }

    @Test
    void shouldReadTheCompanyNumberWithoutParsing() {
        assertThat(PscLinkFinder.companyNumberOf("{\"company_number\":\"sc123456\",\"data\":{}}"))
                .isEqualTo("SC123456");
        assertThat(PscLinkFinder.companyNumberOf("{\"data\":{\"company_number\":\"1\"}}")).isNull();
    }

    @Test
    void shouldFindCompaniesControlledByListedPartiesAndTheirChains() throws Exception {
        Map<String, List<Link>> found = found();

        // person by name and birth month, listed company's subsidiary by number and the company
        // below it, foreign company by name, and the dissolved one (dropped later, by the provider)
        assertThat(found)
                .containsOnlyKeys(
                        "11111111",
                        "66666666",
                        "77777777",
                        "88888888",
                        "99999999",
                        "13131313",
                        "15151515");
        assertThat(found.get("11111111").get(0).party().entity().id()).isEqualTo("uk-RUS9001");
        assertThat(found.get("11111111").get(0).party().matchedBy())
                .isEqualTo("name and date of birth");
        assertThat(found.get("66666666").get(0).party().entity().id()).isEqualTo("uk-RUS9003");
        assertThat(found.get("77777777").get(0).party()).isNull();
        assertThat(found.get("77777777").get(0).ownerCompany()).isEqualTo("66666666");
        assertThat(found.get("88888888").get(0).party().matchedBy()).isEqualTo("name");
        assertThat(found.get("15151515").get(0).party().matchedBy())
                .isEqualTo("name, year of birth and nationality");
    }

    @Test
    void shouldNotMatchNamesakesMinorityHoldersCeasedEntriesOrPeopleWithoutBirthDates()
            throws Exception {
        assertThat(found())
                .doesNotContainKeys(
                        "22222222", "33333333", "44444444", "55555555", "14141414", "16161616");
    }

    @Test
    void shouldNotMatchACompanyByNameWhenRegisteredInAnotherCountry() throws Exception {
        assertThat(found()).doesNotContainKey("10101010");
    }

    @Test
    void shouldReadNationalitiesAndCountriesAsTheSameKeys() {
        assertThat(PscLinkFinder.countries("Russian")).isEqualTo(PscLinkFinder.countries("Russia"));
        assertThat(PscLinkFinder.countries("Cypriot")).isEqualTo(PscLinkFinder.countries("Cyprus"));
        assertThat(PscLinkFinder.countries("England & Wales"))
                .isEqualTo(PscLinkFinder.countries("United Kingdom"));
        assertThat(PscLinkFinder.countries("British,Russian")).containsExactly("uk", "russ");
        assertThat(PscLinkFinder.countries("South Korea"))
                .isNotEqualTo(PscLinkFinder.countries("South Africa"));
    }

    @Test
    void shouldNotTreatTheListedCompanyItselfAsControlled() throws Exception {
        assertThat(found()).doesNotContainKey("00123456");
    }

    @Test
    void shouldReadUkCompanyNumbersOnlyWithUkContext() {
        assertThat(
                        PscLinkFinder.ukCompanyNumber(
                                new Identifier(
                                        IdentifierType.BUSINESS_REGISTRATION,
                                        "UK Company no. 06527449",
                                        null,
                                        null)))
                .isEqualTo("06527449");
        assertThat(
                        PscLinkFinder.ukCompanyNumber(
                                new Identifier(
                                        IdentifierType.REGISTRATION_NUMBER,
                                        "SC123456",
                                        "United Kingdom",
                                        null)))
                .isEqualTo("SC123456");
        // an 8-digit number from elsewhere, such as a Ukrainian EDRPOU code
        assertThat(
                        PscLinkFinder.ukCompanyNumber(
                                new Identifier(
                                        IdentifierType.REGISTRATION_NUMBER,
                                        "32855961",
                                        "Ukraine",
                                        null)))
                .isNull();
        assertThat(
                        PscLinkFinder.ukCompanyNumber(
                                new Identifier(
                                        IdentifierType.REGISTRATION_NUMBER,
                                        "1234567",
                                        "British Virgin Islands",
                                        null)))
                .isNull();
    }

    @Test
    void shouldPadCompanyNumbersToEightCharacters() {
        assertThat(PscLinkFinder.pad("6527449")).isEqualTo("06527449");
        assertThat(PscLinkFinder.pad("SC12345")).isEqualTo("SC012345");
        assertThat(PscLinkFinder.pad("12345678")).isEqualTo("12345678");
    }

    @Test
    void shouldKeyCompanyNamesWithLtdAsLimited() {
        assertThat(PscLinkFinder.companyKey("Volga Trade Ltd."))
                .isEqualTo(PscLinkFinder.companyKey("VOLGA TRADE LIMITED"));
    }
}
