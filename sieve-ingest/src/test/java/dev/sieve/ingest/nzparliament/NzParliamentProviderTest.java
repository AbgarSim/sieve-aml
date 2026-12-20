package dev.sieve.ingest.nzparliament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class NzParliamentProviderTest {

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                NzParliamentProviderTest.class.getResourceAsStream("/nz_parliament_sample.csv")) {
            return NzParliamentProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static SanctionedEntity byId(String id) throws Exception {
        return sample().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void shouldKeepOnlyOpenTermsOfTheLatestParliamentWhenOlderTermsAreListed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "nz-mp-1525",
                        "nz-mp-1185",
                        "nz-mp-1530",
                        "nz-mp-1547",
                        "nz-mp-1409",
                        "nz-mp-1395",
                        "nz-mp-1458",
                        "nz-mp-1537");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("NZ"));
    }

    @Test
    void shouldMapAnElectorateMemberWhenTheRowIsComplete() throws Exception {
        SanctionedEntity e = byId("nz-mp-1525");

        assertThat(e.primaryName().fullName()).isEqualTo("Miles ANDERSON");
        assertThat(e.primaryName().givenName()).isEqualTo("Miles");
        assertThat(e.primaryName().familyName()).isEqualTo("ANDERSON");
        assertThat(e.primaryName().title()).isNull();
        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the New Zealand Parliament for Waitaki, 54th Parliament; party:"
                                + " New Zealand National Party; in this Parliament since"
                                + " 2023-10-14");
    }

    @Test
    void shouldSeparateTitlesWhenTheNameCarriesThem() throws Exception {
        SanctionedEntity brownlee = byId("nz-mp-1185");
        SanctionedEntity reti = byId("nz-mp-1409");

        assertThat(brownlee.primaryName().fullName()).isEqualTo("Gerry BROWNLEE");
        assertThat(brownlee.primaryName().title()).isEqualTo("Rt Hon");
        assertThat(brownlee.remarks())
                .startsWith("Member of the New Zealand Parliament (list member)");
        assertThat(reti.primaryName().fullName()).isEqualTo("Shane RETI");
        assertThat(reti.primaryName().title()).isEqualTo("Hon Dr");
        assertThat(byId("nz-mp-1530").primaryName().title()).isEqualTo("Dr");
    }

    @Test
    void shouldReadTheOpenTermWhenAnEarlierTermWasVacated() throws Exception {
        assertThat(byId("nz-mp-1395").remarks())
                .isEqualTo(
                        "Member of the New Zealand Parliament for Port Waikato, 54th Parliament;"
                                + " party: New Zealand National Party; in this Parliament since"
                                + " 2023-10-14");
    }

    @Test
    void shouldLeaveThePartyOutWhenAChangeOfAffiliationLeftItBlank() throws Exception {
        SanctionedEntity e = byId("nz-mp-1537");

        assertThat(e.primaryName().fullName()).isEqualTo("Tākuta FERRIS");
        assertThat(e.remarks())
                .isEqualTo(
                        "Member of the New Zealand Parliament for Te Tai Tonga, 54th Parliament;"
                                + " in this Parliament since 2023-10-14");
    }

    @Test
    void shouldReadSingleDigitDaysWhenTheDateHasThem() throws Exception {
        assertThat(byId("nz-mp-1458").remarks()).endsWith("since 2023-12-06");
    }

    @Test
    void shouldFailWhenAColumnIsMissing() {
        assertThatThrownBy(() -> NzParliamentProvider.parse("MemberID,Name\n1,\"A, B\"\n"))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenNoTermIsOpen() {
        String csv =
                "MemberID,Name,Parliament,Party,Date_Elected,Method_of_Election,Date_Vacated,"
                        + "Reason_for_Leaving,Electorate_List\n"
                        + "1,\"CARLETON, Hugh\",1,,14/07/1853,General election,25/10/1855,"
                        + "Re-elected,Bay of Islands\n";

        assertThatThrownBy(() -> NzParliamentProvider.parse(csv))
                .isInstanceOf(ListIngestionException.class);
    }
}
