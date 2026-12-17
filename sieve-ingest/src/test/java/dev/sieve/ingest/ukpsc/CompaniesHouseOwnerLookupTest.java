package dev.sieve.ingest.ukpsc;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Reading the Companies House API's owner list. Made-up parties only. */
class CompaniesHouseOwnerLookupTest {

    @Test
    void shouldNormalizeCompanyNumbers() {
        assertThat(CompaniesHouseOwnerLookup.normalize("6527449")).contains("06527449");
        assertThat(CompaniesHouseOwnerLookup.normalize(" sc 12345 ")).contains("SC012345");
        assertThat(CompaniesHouseOwnerLookup.normalize("OE001234")).contains("OE001234");
        assertThat(CompaniesHouseOwnerLookup.normalize("12-345-678")).contains("12345678");
        assertThat(CompaniesHouseOwnerLookup.normalize("ACME LTD")).isEmpty();
        assertThat(CompaniesHouseOwnerLookup.normalize("123456789")).isEmpty();
        assertThat(CompaniesHouseOwnerLookup.normalize(null)).isEmpty();
    }

    @Test
    void shouldReadCurrentOwnersOnly() throws Exception {
        String answer =
                """
                {"items": [
                  {"kind": "individual-person-with-significant-control",
                   "name": "Ms Maria Elin LINDQVIST",
                   "name_elements": {"title": "Ms", "forename": "Maria", "middle_name": "Elin",
                                     "surname": "LINDQVIST"},
                   "date_of_birth": {"month": 4, "year": 1971},
                   "nationality": "Swedish", "country_of_residence": "England",
                   "natures_of_control": ["ownership-of-shares-75-to-100-percent"]},
                  {"kind": "corporate-entity-person-with-significant-control",
                   "name": "Harbour Test Holdings Ltd",
                   "identification": {"country_registered": "Cyprus",
                                      "registration_number": "HE123"},
                   "natures_of_control": ["voting-rights-25-to-50-percent"]},
                  {"kind": "individual-person-with-significant-control",
                   "name": "Mr Former OWNER", "ceased_on": "2020-01-01",
                   "natures_of_control": ["ownership-of-shares-75-to-100-percent"]},
                  {"kind": "super-secure-person-with-significant-control",
                   "description": "super-secure-persons-with-significant-control"},
                  {"kind": "persons-with-significant-control-statement",
                   "statement": "no-individual-or-entity-with-signficant-control"}
                ]}
                """;

        List<RegisteredOwner> owners =
                CompaniesHouseOwnerLookup.parse(new ObjectMapper().readTree(answer));

        assertThat(owners).hasSize(3);
        RegisteredOwner person = owners.get(0);
        assertThat(person.kind()).isEqualTo("person");
        assertThat(person.name()).isEqualTo("Maria Elin LINDQVIST");
        assertThat(person.birthMonth()).isEqualTo("1971-04");
        assertThat(person.nationality()).isEqualTo("Swedish");
        assertThat(person.share()).isEqualTo(75.0);
        RegisteredOwner company = owners.get(1);
        assertThat(company.kind()).isEqualTo("company");
        assertThat(company.country()).isEqualTo("Cyprus");
        assertThat(company.registrationNumber()).isEqualTo("HE123");
        assertThat(owners.get(2).kind()).isEqualTo("protected");
        assertThat(owners.get(2).name()).isNull();
    }
}
