package dev.sieve.ingest.lientsg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class LiPostingViolationsProviderTest {

    private final LiPostingViolationsProvider provider =
            new LiPostingViolationsProvider(
                    URI.create("http://localhost"), HttpClient.newHttpClient());

    @Test
    void shouldReadBusinessAndPersonWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities).hasSize(16);
        assertThat(entities)
                .filteredOn(e -> e.entityType() == EntityType.ORGANIZATION)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A. Vogt Gebäudetechnik AG",
                        "ATRIUM Gerüstbau, Verputz GmbH",
                        "Coolmärk GmbH",
                        "Flexis AG, Zweigniederlassung Zürich",
                        "Isorol Tacker AG",
                        "RG Ladenbau Gera GmbH",
                        "ROJO STAV, s.r.o.",
                        "Tischlerei Salzburger GmbH");
        assertThat(entities)
                .filteredOn(e -> e.entityType() == EntityType.INDIVIDUAL)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Giuseppe Cortese",
                        "Menderes Karahan",
                        "Karlheinz Bickel",
                        "Philip Guillaume",
                        "Florim Çekaj",
                        "René Graf",
                        "Jozef Visnák",
                        "Johannes Salzburger");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("li-entsg-[0-9a-f]{12}(-p)?");
                            assertThat(e.listSource()).isEqualTo(ListSource.LI_POSTING_VIOLATIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.programs().get(0).code()).isEqualTo("LI EntsG Art. 9");
                            assertThat(e.lastUpdated())
                                    .isEqualTo(Instant.parse("2026-12-04T00:00:00Z"));
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldKeepDateProvisionAndAddressWhenTheRowHasThem() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity vogt = entities.get(0);

        assertThat(vogt.listedDate()).isEqualTo(Instant.parse("2026-07-28T00:00:00Z"));
        assertThat(vogt.remarks())
                .isEqualTo(
                        "Violation of the Entsendegesetz (Art. 9 Abs. 3 Bst. b i.v.m. Art.7"
                                + " Abs.2), legally binding since 28.07.2026");
        Address address = vogt.addresses().get(0);
        assertThat(address.city()).isEqualTo("Triesen");
        assertThat(address.postalCode()).isEqualTo("9495");
        assertThat(address.country()).isEqualTo("LI");

        SanctionedEntity isorol = entities.get(8);
        assertThat(isorol.primaryName().fullName()).isEqualTo("Isorol Tacker AG");
        assertThat(isorol.addresses().get(0).country()).isEqualTo("CH");
        assertThat(isorol.addresses().get(0).postalCode()).isEqualTo("8620");
        SanctionedEntity gera = entities.get(10);
        assertThat(gera.addresses().get(0).country()).isEqualTo("DE");
    }

    @Test
    void shouldLinkPersonToBusinessWhenTheRowNamesOne() throws Exception {
        List<SanctionedEntity> entities = parseSample();
        SanctionedEntity business = entities.get(0);
        SanctionedEntity person = entities.get(1);

        assertThat(person.id()).isEqualTo(business.id() + "-p");
        assertThat(person.primaryName().title()).isEqualTo("Herr");
        assertThat(person.addresses()).isEmpty();
        assertThat(person.relations()).hasSize(1);
        assertThat(person.relations().get(0).type()).isEqualTo(RelationType.LINKED);
        assertThat(person.relations().get(0).targetId()).isEqualTo(business.id());
    }

    @Test
    void shouldSplitResponsiblePersonWhenSeparatedBySemicolon() {
        LiPostingViolationsProvider.Violation v =
                LiPostingViolationsProvider.Violation.parse(
                        List.of(
                                "27.10.2025",
                                "Example Bau; Herr Max Muster",
                                "Musterweg 1, AT-6800 Feldkirch",
                                "Art. 9 Abs. 3 Bst. a i.v.m. Art.4"));

        assertThat(v.business()).isEqualTo("Example Bau");
        assertThat(v.person()).isEqualTo("Max Muster");
        assertThat(v.date()).isEqualTo(LocalDate.of(2025, 10, 27));
        assertThat(v.address().country()).isEqualTo("AT");
    }

    @Test
    void shouldFailWhenTheBodyIsNotAPdf() {
        byte[] body = "<html>Not found</html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> provider.parseResponse(body))
                .isInstanceOf(ListIngestionException.class);
    }

    private List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/li_entsg_sample.pdf")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
