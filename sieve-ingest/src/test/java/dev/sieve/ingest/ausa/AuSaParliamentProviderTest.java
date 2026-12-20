package dev.sieve.ingest.ausa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuSaParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode read(String name) throws Exception {
        try (InputStream in = AuSaParliamentProviderTest.class.getResourceAsStream(name)) {
            return MAPPER.readTree(in);
        }
    }

    private static List<SanctionedEntity> sample() throws Exception {
        return AuSaParliamentProvider.parse(
                read("/au_sa_parliament_assembly_sample.json"),
                read("/au_sa_parliament_council_sample.json"));
    }

    @Test
    void shouldReadBothHousesWhenBothListsAreParsed() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(10);
        assertThat(entities.subList(0, 6))
                .allSatisfy(
                        e ->
                                assertThat(e.programs())
                                        .extracting(SanctionsProgram::code)
                                        .containsExactly("AU-SA-HA"));
        assertThat(entities.subList(6, 10))
                .allSatisfy(
                        e ->
                                assertThat(e.programs())
                                        .extracting(SanctionsProgram::code)
                                        .containsExactly("AU-SA-LC"));
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldBuildTheNameAndRoleWhenTheMemberHasADistrict() throws Exception {
        SanctionedEntity member = sample().get(0);

        assertThat(member.id()).isEqualTo("au-sa-mp-7340");
        assertThat(member.primaryName().fullName()).isEqualTo("James Peter Agness");
        assertThat(member.primaryName().middleName()).isEqualTo("Peter");
        assertThat(member.primaryName().title()).isEqualTo("Mr");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the South Australian House of Assembly for Light; party: ALP");
    }

    @Test
    void shouldAddThePreferredNameAndPositionsWhenGiven() throws Exception {
        SanctionedEntity member = sample().get(4);

        assertThat(member.primaryName().fullName()).isEqualTo("Anastasios Koutsantonis");
        assertThat(member.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Tom Koutsantonis");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the South Australian House of Assembly for West Torrens; party:"
                                + " ALP; Treasurer; Minister for Energy and Mining; Minister for Public"
                                + " Sector; Leader of Government Business in the House of Assembly");
    }

    @Test
    void shouldTrimNamesWhenTheCouncilListPadsThem() throws Exception {
        SanctionedEntity member = sample().get(6);

        assertThat(member.primaryName().fullName()).isEqualTo("Cory Bernardi");
        assertThat(member.remarks())
                .isEqualTo(
                        "Member of the South Australian Legislative Council; party: Pauline Hanson's"
                                + " One Nation");
    }

    @Test
    void shouldFailWhenTheCouncilListIsEmpty() {
        assertThatThrownBy(
                        () ->
                                AuSaParliamentProvider.parse(
                                        read("/au_sa_parliament_assembly_sample.json"),
                                        MAPPER.readTree("{\"memberContacts\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
