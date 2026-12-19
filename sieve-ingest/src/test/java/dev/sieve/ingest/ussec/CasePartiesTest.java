package dev.sieve.ingest.ussec;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class CasePartiesTest {

    @Test
    void shouldSplitOnCommasAndFinalAndWhenCaptionListsPeople() {
        assertThat(names("Angelo Mozilo, David Sambol and Eric Sieracki"))
                .containsExactly("Angelo Mozilo", "David Sambol", "Eric Sieracki");
        assertThat(names("Charles W. Crouse and Norman R. Hess"))
                .containsExactly("Charles W. Crouse", "Norman R. Hess");
    }

    @Test
    void shouldKeepCompanySuffixesWithTheirNames() {
        assertThat(
                        names(
                                "AIC, Inc., Community Bankers Securities, LLC, Nicholas D."
                                        + " Skaltsounis, John B. Guyette and John R. Graves"))
                .containsExactly(
                        "AIC, Inc.",
                        "Community Bankers Securities, LLC",
                        "Nicholas D. Skaltsounis",
                        "John B. Guyette",
                        "John R. Graves");
        assertThat(names("7S Oil and Gas, LLC and William Alexander Sewell"))
                .containsExactly("7S Oil and Gas, LLC", "William Alexander Sewell");
        assertThat(names("Charles C. Slowey, Jr., Endeavor Partners, LLC"))
                .containsExactly("Charles C. Slowey, Jr.", "Endeavor Partners, LLC");
    }

    @Test
    void shouldSplitOnSemicolonsWhenCaptionUsesThem() {
        assertThat(
                        names(
                                "Apollo Management V, L.P.; Apollo Management VI, L.P.; Apollo"
                                        + " Management VII, L.P.; and Apollo Commodities Management,"
                                        + " L.P."))
                .containsExactly(
                        "Apollo Management V, L.P.",
                        "Apollo Management VI, L.P.",
                        "Apollo Management VII, L.P.",
                        "Apollo Commodities Management, L.P.");
    }

    @Test
    void shouldKeepFirmNamesWithCommasAndAmpersand() {
        List<CaseParties> parties =
                CaseParties.split(
                        "Bank of America, N.A., Banc of America Mortgage Securities, Inc., and"
                                + " Merrill Lynch, Pierce, Fenner &Smith, Inc. f/k/a Banc of America"
                                + " Securities LLC");

        assertThat(parties)
                .extracting(CaseParties::name)
                .containsExactly(
                        "Bank of America, N.A.",
                        "Banc of America Mortgage Securities, Inc.",
                        "Merrill Lynch, Pierce, Fenner &Smith, Inc.");
        assertThat(parties.get(2).aliases()).containsExactly("Banc of America Securities LLC");
        assertThat(names("Becton, Dickinson, and Company"))
                .containsExactly("Becton, Dickinson, and Company");
    }

    @Test
    void shouldReadAliasesWhenCaptionNamesThem() {
        List<CaseParties> augustine =
                CaseParties.split(
                        "Augustine Capital Management, LLC (f/k/a Augustine Capital Management,"
                                + " Inc.), John T. Porter, and Thomas F. Duszynski, CPA");
        assertThat(augustine)
                .extracting(CaseParties::name)
                .containsExactly(
                        "Augustine Capital Management, LLC",
                        "John T. Porter",
                        "Thomas F. Duszynski");
        assertThat(augustine.get(0).aliases())
                .containsExactly("Augustine Capital Management, Inc.");

        List<CaseParties> aon =
                CaseParties.split(
                        "Aon Investments USA Inc., fka Aon Hewitt Investment Consulting, Inc.");
        assertThat(aon).extracting(CaseParties::name).containsExactly("Aon Investments USA Inc.");
        assertThat(aon.get(0).aliases()).containsExactly("Aon Hewitt Investment Consulting, Inc.");

        List<CaseParties> covia =
                CaseParties.split(
                        "Covia Holdings Corp. and Fairmount Santrol Holdings, Inc. now known as"
                                + " Bison Merger Sub I, LLC");
        assertThat(covia)
                .extracting(CaseParties::name)
                .containsExactly("Covia Holdings Corp.", "Fairmount Santrol Holdings, Inc.");
        assertThat(covia.get(1).aliases()).containsExactly("Bison Merger Sub I, LLC");

        List<CaseParties> china =
                CaseParties.split("Sun Li, Lai Fun Sim a/k/a Stella Sim, Jun Tang Zhao");
        assertThat(china).extracting(CaseParties::name).contains("Lai Fun Sim");
        assertThat(china.get(1).aliases()).containsExactly("Stella Sim");
    }

    @Test
    void shouldDropNicknamesDescriptionsAndEtAl() {
        assertThat(names("William (“Rocky”) Reininger, and Mark Borden"))
                .containsExactly("William Reininger", "Mark Borden");
        assertThat(names("Khaled “Kal” Bassily")).containsExactly("Khaled Bassily");
        assertThat(
                        names(
                                "Angelo Mozilo and Eric Sieracki (former executives of Countrywide"
                                        + " Financial Corporation)"))
                .containsExactly("Angelo Mozilo", "Eric Sieracki");
        assertThat(names("Chatham Asset Management, LLC, et al."))
                .containsExactly("Chatham Asset Management, LLC");
        assertThat(names("In the Matter of Michael Mendes")).containsExactly("Michael Mendes");
        assertThat(names("- Cory D. Williams")).containsExactly("Cory D. Williams");
        assertThat(names("Securities America Advisors, Inc. (3-20381)"))
                .containsExactly("Securities America Advisors, Inc.");
    }

    @Test
    void shouldTurnSurnameFirstWhenCaptionIsTwoSingleWords() {
        assertThat(names("Burleson, James")).containsExactly("James Burleson");
        assertThat(names("Kaplan, David, Esq., et al.")).containsExactly("David Kaplan");
    }

    @Test
    void shouldSplitOnFirstAndWhenPersonComesFirst() {
        assertThat(names("Robert J. Vitale and Realty Acquisitions and Trust, Inc."))
                .containsExactly("Robert J. Vitale", "Realty Acquisitions and Trust, Inc.");
        assertThat(
                        names(
                                "Mancera, S.C., Alejandro Valdez Mendoza, C.P., and Angel Radames Corral"
                                        + " Nieblas, C.P."))
                .containsExactly(
                        "Mancera, S.C.",
                        "Alejandro Valdez Mendoza",
                        "Angel Radames Corral Nieblas");
    }

    @Test
    void shouldEndAliasAtAndWhenAnotherPartyFollows() {
        List<CaseParties> ford =
                CaseParties.split("Henry Ford f/k/a Cleothus Lefty Jackson and Fallcatcher, Inc.");
        assertThat(ford)
                .extracting(CaseParties::name)
                .containsExactly("Henry Ford", "Fallcatcher, Inc.");
        assertThat(ford.get(0).aliases()).containsExactly("Cleothus Lefty Jackson");

        List<CaseParties> zhou =
                CaseParties.split(
                        "Huakang Zhou (a/k/a David Zhou) and Warner Technology and Investment"
                                + " Corporation");
        assertThat(zhou)
                .extracting(CaseParties::name)
                .containsExactly("Huakang Zhou", "Warner Technology and Investment Corporation");
        assertThat(zhou.get(0).aliases()).containsExactly("David Zhou");
    }

    @Test
    void shouldReadOddCaptionsFromThePage() {
        List<CaseParties> feuer =
                CaseParties.split(
                        "Murray A. Huberfeld, Moshe aka “Mark” Feuer, Scott A. Taylor, David B."
                                + " Bodner, and SEC et al. v. Platinum Management (NY) LLC et al.");
        assertThat(feuer)
                .extracting(CaseParties::name)
                .containsExactly(
                        "Murray A. Huberfeld",
                        "Moshe Feuer",
                        "Scott A. Taylor",
                        "David B. Bodner",
                        "Platinum Management LLC");
        assertThat(feuer.get(1).aliases()).containsExactly("Mark Feuer");

        List<CaseParties> hii =
                CaseParties.split(
                        "Health Insurance Innovations, Inc., now named Benefytt Technologies, Inc.,"
                                + " and Gavin D. Southwell");
        assertThat(hii)
                .extracting(CaseParties::name)
                .containsExactly("Health Insurance Innovations, Inc.", "Gavin D. Southwell");
        assertThat(hii.get(0).aliases()).containsExactly("Benefytt Technologies, Inc.");
        assertThat(names("Train, Babcock Advisors LLC"))
                .containsExactly("Train, Babcock Advisors LLC");
        assertThat(names("Palm House Hotel, LLLP, Joseph J. Walsh, Sr., and Robert V. Matthews"))
                .containsExactly(
                        "Palm House Hotel, LLLP", "Joseph J. Walsh, Sr.", "Robert V. Matthews");
        assertThat(names("Peter Kolokouris, and the Kolokouris Family Traders"))
                .containsExactly("Peter Kolokouris", "Kolokouris Family Traders");
    }

    @Test
    void shouldTellOrganisationsFromPeople() {
        assertThat(CaseParties.looksLikeOrganisation("BOKF, NA")).isTrue();
        assertThat(CaseParties.looksLikeOrganisation("Ernst & Young LLP")).isTrue();
        assertThat(CaseParties.looksLikeOrganisation("Anne M. Pember")).isFalse();
    }

    private static List<String> names(String caption) {
        return CaseParties.split(caption).stream().map(CaseParties::name).toList();
    }
}
