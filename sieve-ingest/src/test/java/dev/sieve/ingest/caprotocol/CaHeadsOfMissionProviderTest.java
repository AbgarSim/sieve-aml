package dev.sieve.ingest.caprotocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CaHeadsOfMissionProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                CaHeadsOfMissionProviderTest.class.getResourceAsStream(
                        "/ca_heads_of_mission_sample.html")) {
            return CaHeadsOfMissionProvider.parse(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> entities, String fullName) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(fullName))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadNamedHeadsAndSpousesWhenParsingThePage() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "M. Hassan SOROOSH Y.",
                        "Artemis MALO",
                        "Hysni SINO",
                        "Ronald SANDERS",
                        "Susan Indrani SANDERS",
                        "Bafetigue OUATTARA",
                        "Masseni OUATTARA NEE OUATTARA",
                        "Geneviève Anne M. TUTS",
                        "William James SHAPCOTT",
                        "Ivan JURKOVIC",
                        "Sabah Nizar Rashid AL RAFIE",
                        "Ahmad Ghazwan NADHOM",
                        "Grietje LANDMAN",
                        "Martin Julian VONNO",
                        "Feda Musa Zaid ABDELHADY");
        assertThat(entities).allSatisfy(e -> assertThat(e.id()).matches("ca-hom-[0-9a-f]{12}"));
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(entities.stream().filter(e -> e.topics().contains(RiskTopic.PEP))).hasSize(9);
        assertThat(entities.stream().filter(e -> e.topics().contains(RiskTopic.RCA))).hasSize(6);
    }

    @Test
    void shouldKeepTitleMissionAndCountryWhenReadingAHeadOfMission() throws IOException {
        SanctionedEntity m = named(sample(), "Artemis MALO");

        assertThat(m.remarks())
                .isEqualTo(
                        "Head of mission accredited to Canada for ALBANIA; Ambassador; Embassy of"
                                + " the Republic of Albania (Ottawa); styled Her Excellency Artemis"
                                + " MALO");
        assertThat(m.nationalities()).containsExactly("AL");
        assertThat(m.gender()).isEqualTo(Gender.FEMALE);
        assertThat(m.primaryName().givenName()).isEqualTo("Artemis");
        assertThat(m.primaryName().familyName()).isEqualTo("MALO");
        assertThat(m.primaryName().title()).isEqualTo("Her Excellency");
        assertThat(m.programs())
                .singleElement()
                .satisfies(p -> assertThat(p.code()).isEqualTo("CA-HEADS-OF-MISSION"));
    }

    @Test
    void shouldLinkTheSpouseToTheHeadOfMissionWhenOneIsNamed() throws IOException {
        List<SanctionedEntity> entities = sample();
        SanctionedEntity head = named(entities, "Sabah Nizar Rashid AL RAFIE");
        SanctionedEntity spouse = named(entities, "Ahmad Ghazwan NADHOM");

        assertThat(spouse.topics()).containsExactly(RiskTopic.RCA);
        assertThat(spouse.gender()).isEqualTo(Gender.MALE);
        assertThat(spouse.nationalities()).isEmpty();
        assertThat(spouse.relations())
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.type()).isEqualTo(RelationType.FAMILY);
                            assertThat(r.targetId()).isEqualTo(head.id());
                            assertThat(r.role()).isEqualTo("spouse");
                        });
        assertThat(spouse.remarks())
                .isEqualTo(
                        "Spouse of Her Excellency Sabah Nizar Rashid AL RAFIE, head of mission"
                                + " accredited to Canada for JORDAN; listed as Mr. Ahmad Ghazwan"
                                + " NADHOM*");
    }

    @Test
    void shouldStripLongerStylesAndKeepBracketedNameWhenPresent() throws IOException {
        List<SanctionedEntity> entities = sample();

        SanctionedEntity nuncio = named(entities, "Ivan JURKOVIC");
        assertThat(nuncio.primaryName().title()).isEqualTo("His Excellency The Most Reverend");
        assertThat(nuncio.remarks()).contains("Apostolic Nuncio");
        assertThat(named(entities, "Ronald SANDERS").gender()).isEqualTo(Gender.MALE);
        assertThat(named(entities, "Grietje LANDMAN").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("MARGRIET VONNO");
        assertThat(named(entities, "Feda Musa Zaid ABDELHADY").gender()).isEqualTo(Gender.FEMALE);
        assertThat(named(entities, "Geneviève Anne M. TUTS").nationalities()).isEmpty();
    }

    @Test
    void shouldKeepTheSameIdWhenTheSalutationChanges() throws IOException {
        String html =
                "<span id=\"ctl00_MainContent_ctl00_SearchResultItems_ctl01_lblCountryName\">"
                        + "PALESTINE</span>"
                        + "<span id=\"ctl00_MainContent_ctl00_SearchResultItems_ctl01_lblName\">"
                        + "Her Excellency Feda Musa Zaid ABDELHADY</span>";

        assertThat(CaHeadsOfMissionProvider.parse(html).get(0).id())
                .isEqualTo(named(sample(), "Feda Musa Zaid ABDELHADY").id());
    }

    @Test
    void shouldFailWhenThePageNamesNoOne() {
        assertThatThrownBy(() -> CaHeadsOfMissionProvider.parse("<html></html>"))
                .isInstanceOf(ListIngestionException.class);
    }
}
