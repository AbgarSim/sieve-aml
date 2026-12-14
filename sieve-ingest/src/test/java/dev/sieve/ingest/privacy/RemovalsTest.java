package dev.sieve.ingest.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import java.io.StringReader;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RemovalsTest {

    private static SanctionedEntity person(
            String id,
            String name,
            Set<RiskTopic> topics,
            String remarks,
            List<SanctionsProgram> programs,
            List<Relation> relations) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.WIKIDATA_PEP,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                remarks,
                programs,
                null,
                Instant.EPOCH,
                topics,
                relations);
    }

    private static Removals removals(String lines) throws Exception {
        return Removals.parse(new StringReader(lines));
    }

    @Test
    void shouldRemoveAPepAndWhatItsRelativesSayAboutThem() throws Exception {
        SanctionedEntity pep =
                person(
                        "wd-Q1",
                        "Anna Minister",
                        Set.of(RiskTopic.PEP),
                        "Minister",
                        List.of(),
                        List.of());
        SanctionedEntity onlyRelative =
                person(
                        "wd-Q2",
                        "Boris Spouse",
                        Set.of(RiskTopic.RCA),
                        "Spouse of Anna Minister (PEP tier 1, Q1)\nSource: https://www.wikidata.org/wiki/Q2",
                        List.of(
                                new SanctionsProgram(
                                        "spouse of Anna Minister",
                                        "RCA tier 1",
                                        ListSource.WIKIDATA_PEP)),
                        List.of(
                                new Relation(
                                        RelationType.FAMILY, "wd-Q1", "spouse", null, null, null)));
        SanctionedEntity twoLinks =
                person(
                        "wd-Q3",
                        "Carl Sibling",
                        Set.of(RiskTopic.RCA, RiskTopic.PEP),
                        "Member of parliament\nSibling of Anna Minister (PEP tier 1, Q1)\nSibling of Dora Judge (PEP tier 2, Q4)",
                        List.of(
                                new SanctionsProgram(
                                        "sibling of Anna Minister",
                                        "RCA tier 1",
                                        ListSource.WIKIDATA_PEP),
                                new SanctionsProgram(
                                        "sibling of Dora Judge",
                                        "RCA tier 2",
                                        ListSource.WIKIDATA_PEP)),
                        List.of(
                                new Relation(
                                        RelationType.FAMILY, "wd-Q1", "sibling", null, null, null),
                                new Relation(
                                        RelationType.FAMILY,
                                        "wd-Q4",
                                        "sibling",
                                        null,
                                        null,
                                        null)));

        List<SanctionedEntity> kept =
                removals("# comment\nWIKIDATA_PEP\twd-Q1\t2026-12-14\terasure\n")
                        .apply(ListSource.WIKIDATA_PEP, List.of(pep, onlyRelative, twoLinks));

        assertThat(kept).extracting(SanctionedEntity::id).containsExactly("wd-Q3");
        SanctionedEntity carl = kept.get(0);
        assertThat(carl.topics()).containsExactlyInAnyOrder(RiskTopic.RCA, RiskTopic.PEP);
        assertThat(carl.relations()).extracting(Relation::targetId).containsExactly("wd-Q4");
        assertThat(carl.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("sibling of Dora Judge");
        assertThat(carl.remarks()).doesNotContain("Anna Minister").contains("Dora Judge");
    }

    @Test
    void shouldKeepAnOfficialListing() throws Exception {
        SanctionedEntity sanctioned =
                person(
                        "wd-Q9",
                        "Ivan Oligarch",
                        Set.of(RiskTopic.PEP, RiskTopic.SANCTION),
                        null,
                        List.of(),
                        List.of());
        List<SanctionedEntity> fetched = List.of(sanctioned);

        assertThat(
                        removals("WIKIDATA_PEP\twd-Q9\t2026-12-14\tobjection\n")
                                .apply(ListSource.WIKIDATA_PEP, fetched))
                .containsExactly(sanctioned);
    }

    @Test
    void shouldLeaveOtherListsAlone() throws Exception {
        List<SanctionedEntity> fetched =
                List.of(
                        person(
                                "wd-Q1",
                                "Anna Minister",
                                Set.of(RiskTopic.PEP),
                                null,
                                List.of(),
                                List.of()));
        assertThat(
                        removals("WIKIDATA_PEP\twd-Q1\t2026-12-14\terasure\n")
                                .apply(ListSource.OFAC_SDN, fetched))
                .isSameAs(fetched);
    }

    @Test
    void shouldRejectMalformedLinesAndShipAnEmptyList() {
        assertThatThrownBy(() -> removals("WIKIDATA_PEP\twd-Q1\t2026-12-14\n"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> removals("WIKIDATA_PEP\twd-Q1\t2026-12-14\tbecause I said so\n"))
                .hasMessageContaining("unknown ground");
        assertThat(Removals.standard().size()).isZero();
    }
}
