package dev.sieve.ingest.zwparl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ZwParliamentProviderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                ZwParliamentProviderTest.class.getResourceAsStream("/zw_parliament_sample.json")) {
            return ZwParliamentProvider.parse(MAPPER.readTree(in));
        }
    }

    @Test
    void shouldKeepSittingMembersWhenRecordsAreArchivedOrFromEarlierParliaments() throws Exception {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "zw-parl-1442",
                        "zw-parl-1590",
                        "zw-parl-1502",
                        "zw-parl-1572",
                        "zw-parl-1589",
                        "zw-parl-1540",
                        "zw-parl-1588");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void shouldGiveConstituencyPartyAndBirthWhenTheRecordHasThem() throws Exception {
        SanctionedEntity m = sample().get(0);

        assertThat(m.primaryName().fullName()).isEqualTo("Fred Moyo");
        assertThat(m.primaryName().title()).isNull();
        assertThat(m.datesOfBirth()).containsExactly(LocalDate.of(1957, 5, 6));
        assertThat(m.placesOfBirth()).containsExactly("Zvishavane");
        assertThat(m.gender()).isEqualTo(Gender.MALE);
        assertThat(m.nationalities()).containsExactly("ZW");
        assertThat(m.remarks())
                .isEqualTo(
                        "Member of the National Assembly of Zimbabwe (constituency) for"
                                + " Zvishavane-Runde, Midlands province; party: ZANU-PF");
    }

    @Test
    void shouldKeepTheTitleApartWhenTheSenatorIsAChief() throws Exception {
        SanctionedEntity c = sample().get(1);

        assertThat(c.primaryName().fullName()).isEqualTo("Chireya");
        assertThat(c.primaryName().title()).isEqualTo("Chief");
        assertThat(c.gender()).isNull();
        assertThat(c.remarks())
                .isEqualTo("Member of the Senate of Zimbabwe (chief); party: Chiefs");
    }

    @Test
    void shouldAddTheNicknameAsAliasWhenOneIsGiven() throws Exception {
        SanctionedEntity g = sample().get(5);

        assertThat(g.aliases())
                .singleElement()
                .satisfies(
                        a -> {
                            assertThat(a.fullName()).isEqualTo("GUDO GURU RE UZUMBA");
                            assertThat(a.nameType()).isEqualTo(NameType.AKA);
                        });
        assertThat(g.primaryName().title()).isEqualTo("ALDERMAN");
        assertThat(sample().get(2).remarks())
                .isEqualTo(
                        "Member of the National Assembly of Zimbabwe (women's quota); party: CCC");
    }

    @Test
    void shouldFailWhenNoMemberIsSitting() {
        assertThatThrownBy(() -> ZwParliamentProvider.parse(MAPPER.readTree("{\"members\":[]}")))
                .isInstanceOf(ListIngestionException.class);
    }
}
