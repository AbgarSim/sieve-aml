package dev.sieve.ingest.usmedicaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsNeMedicaidExclusionsProviderTest {

    private static final UsNeMedicaidExclusionsProvider PROVIDER =
            new UsNeMedicaidExclusionsProvider(
                    URI.create("http://localhost/excluded.pdf"), HttpClient.newHttpClient());

    // The first and last of the sixteen pages of the real PDF (read 2026-12-20): the notes, the
    // header and 75 people on the first page, 35 organisation rows on the last.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsNeMedicaidExclusionsProviderTest.class.getResourceAsStream(
                        "/us_ne_medicaid_sample.pdf")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(List<SanctionedEntity> all, String name) {
        return all.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadEveryRowAndMergeRepeatedOrganisations() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all).hasSize(98);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).filteredOn(e -> e.entityType() == EntityType.INDIVIDUAL).hasSize(73);
        assertThat(all.get(0).primaryName().fullName()).isEqualTo("Aakosha Barber");
        assertThat(all.get(all.size() - 1).primaryName().fullName()).isEqualTo("Zogar Wheels, LLC");
        assertThat(named(all, "Shopko Optical").identifiers())
                .extracting(Identifier::value)
                .containsExactly("1396797544", "1942252465", "1033161559", "1649222878");
    }

    @Test
    void shouldMapPersonWithSanctionDetails() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.id()).startsWith("us-ne-med-");
        assertThat(e.listSource()).isEqualTo(ListSource.US_NE_MEDICAID_EXCLUSIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().givenName()).isEqualTo("Aakosha");
        assertThat(e.primaryName().familyName()).isEqualTo("Barber");
        assertThat(e.identifiers()).extracting(Identifier::value).containsExactly("1346103629");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-09-20T00:00:00Z"));
        assertThat(e.remarks())
                .isEqualTo(
                        "Nebraska Medicaid EX-Exclusion (PM-Permanent) from 2026-09-20; added to"
                                + " the list 2026-09-28; provider type: 98-NFOCUS Provider; reason:"
                                + " VN-Violation of NMAP Policy");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
    }

    @Test
    void shouldKeepRowWithoutDateAdded() throws Exception {
        SanctionedEntity e = named(sample(), "Alesa Melcher");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2012-12-20T00:00:00Z"));
        assertThat(e.remarks()).doesNotContain("added to the list");
    }

    @Test
    void shouldReadLastFirstOrganisationCellAsPerson() throws Exception {
        SanctionedEntity e = named(sample(), "Jason Rohr");
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().familyName()).isEqualTo("Rohr");
        assertThat(named(sample(), "Shopko Stores Operating Co, LLC").entityType())
                .isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldSplitDbaNameWhenItNamesAnotherBusiness() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(named(all, "TTM Enterprise LLC").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("A Step Above Home Care");
        assertThat(named(all, "Wanek Pharmacy (CW INC DBA as)").aliases()).isEmpty();
    }

    @Test
    void shouldReadOtherNamesInBrackets() {
        List<NameInfo> aliases = new ArrayList<>();
        NameInfo name =
                UsNeMedicaidExclusionsProvider.personWithAliases(
                        "Lawanda Cook (aka's Gould & Sherman)", aliases);
        assertThat(name.fullName()).isEqualTo("Lawanda Cook");
        assertThat(aliases)
                .extracting(NameInfo::fullName)
                .containsExactly("Lawanda Gould", "Lawanda Sherman");
        assertThat(aliases).extracting(NameInfo::nameType).containsOnly(NameType.AKA);

        aliases.clear();
        UsNeMedicaidExclusionsProvider.personWithAliases(
                "Kyanna Pierce (aka Pierce, Kyonna)", aliases);
        assertThat(aliases).extracting(NameInfo::fullName).containsExactly("Kyonna Pierce");

        aliases.clear();
        name =
                UsNeMedicaidExclusionsProvider.personWithAliases(
                        "Anastasia A Phillips (aka) Scott", aliases);
        assertThat(name.fullName()).isEqualTo("Anastasia A Phillips");
        assertThat(aliases).extracting(NameInfo::fullName).containsExactly("Anastasia A Scott");

        aliases.clear();
        UsNeMedicaidExclusionsProvider.personWithAliases("Cherie Carter (Bender)", aliases);
        assertThat(aliases).extracting(NameInfo::fullName).containsExactly("Cherie Bender");
    }

    @Test
    void shouldFailWhenNotAPdf() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html>Not found</html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("Nebraska");
    }
}
