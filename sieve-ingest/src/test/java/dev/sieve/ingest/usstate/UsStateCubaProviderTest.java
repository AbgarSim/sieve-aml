package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsStateCubaProviderTest {

    @Test
    void shouldReadEveryRestrictedEntryWhenPageHasHeadingsAndAliasLines() throws Exception {
        List<SanctionedEntity> entities = restricted();

        assertThat(entities).hasSize(18);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.US_STATE_CUBA);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.id()).startsWith("us-cuba-crl-");
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                            assertThat(e.programs())
                                    .extracting(SanctionsProgram::code)
                                    .containsExactly("CRL");
                            assertThat(e.listedDate()).isNotNull();
                        });
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("Ministries", "Cayo Santa Maria", "Torre K");
    }

    @Test
    void shouldKeepAcronymAsAliasWhenEntryHasEmDash() throws Exception {
        SanctionedEntity minfar =
                byName(restricted(), "Ministerio de las Fuerzas Armadas Revolucionarias");

        assertThat(minfar.aliases()).extracting(NameInfo::fullName).containsExactly("MINFAR");
        assertThat(minfar.remarks()).isEqualTo("Ministries");
        assertThat(minfar.listedDate()).isEqualTo(Instant.parse("2025-02-06T00:00:00Z"));

        assertThat(byName(restricted(), "Agencia Servicios Aduanales").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ADESA", "ASAT");
        assertThat(byName(restricted(), "Agencia Servicios Aduanales").remarks())
                .contains("Customs Services");
    }

    @Test
    void shouldAddAlsoAndAliasLinesToEntryAbove() throws Exception {
        SanctionedEntity iberostar = byName(restricted(), "Iberostar Selection La Habana");

        assertThat(iberostar.aliases()).extracting(NameInfo::fullName).containsExactly("Torre K");
        assertThat(iberostar.listedDate()).isEqualTo(Instant.parse("2025-07-14T00:00:00Z"));

        assertThat(
                        byName(
                                        restricted(),
                                        "Agencia de Certificación y Consultoría de Seguridad y Protección")
                                .aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "ACERPROT",
                        "Empresa de Certificación de Sistemas de Seguridad y Protección");
    }

    @Test
    void shouldSplitBracketsIntoAcronymsAndActivitiesWhenEntryEndsWithThem() throws Exception {
        List<SanctionedEntity> entities = restricted();

        assertThat(byName(entities, "Banco Financiero Internacional S.A.").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("BFI");
        SanctionedEntity orbit = byName(entities, "Orbit, S.A.");
        assertThat(orbit.aliases()).isEmpty();
        assertThat(orbit.remarks()).isEqualTo("Additional Subentities of CIMEX\nRemittances");
        assertThat(orbit.listedDate()).isEqualTo(Instant.parse("2025-03-10T00:00:00Z"));
        assertThat(byName(entities, "Marina Gaviota Cabo de San Antonio").remarks())
                .isEqualTo("Marinas\nPinar del Rio");
        assertThat(byName(entities, "Joyería Coral Negro").remarks())
                .isEqualTo("Stores in Old Havana\nAdditional locations throughout Cuba");
        assertThat(byName(entities, "Diving Center – Marina Gaviota")).isNotNull();
        assertThat(byName(entities, "Golden Tulip Aguas Claras").remarks())
                .isEqualTo(
                        "Hotels in Villa Clara Province, Cayo Santa Maria\n"
                                + "Also listed as Gran Muthu Cayo Santa María effective 2025-07-14");
    }

    @Test
    void shouldReadPropertiesWithAddressesAndProvinces() throws Exception {
        List<SanctionedEntity> entities = accommodations();

        assertThat(entities).hasSize(12);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("us-cuba-cpal-");
                            assertThat(e.programs())
                                    .extracting(SanctionsProgram::code)
                                    .containsExactly("CPAL");
                            assertThat(e.addresses()).hasSize(1);
                            assertThat(e.addresses().get(0).country()).isEqualTo("CU");
                        });
        SanctionedEntity moka = byName(entities, "Hotel Moka");
        Address address = moka.addresses().get(0);
        assertThat(address.stateOrProvince()).isEqualTo("Pinar del Río");
        assertThat(address.fullAddress())
                .isEqualTo(
                        "Autopista Habana-Pinar del Río, Km 52 ½, Las Terrazas, Pinar del Rio, Cuba"
                                + " 24 700");
        assertThat(moka.listedDate()).isEqualTo(Instant.parse("2020-09-28T00:00:00Z"));
    }

    @Test
    void shouldReadBoldAliasesWhenPropertyHasAkaOrOrNames() throws Exception {
        List<SanctionedEntity> entities = accommodations();

        assertThat(byName(entities, "La Ermita").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Horizontes La Ermita");
        assertThat(byName(entities, "La Ermita").addresses().get(0).fullAddress())
                .isEqualTo("Carretera de La Ermita, km 1. 5, Vinales, Cuba 22 400");
        assertThat(byName(entities, "Blau Marina Varadero Resort").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Fiesta Americana Punta Varadero", "Fiesta Club Adults Only");
        assertThat(byName(entities, "Villa Punta Blanca").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hotel Punta Blanca");
        assertThat(byName(entities, "Meliá Cayo Santa María").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Sol Cayo Santa Maria");
        SanctionedEntity iberostar = byName(entities, "Iberostar Selection La Habana");
        assertThat(iberostar.aliases()).extracting(NameInfo::fullName).containsExactly("Torre K");
        assertThat(iberostar.addresses().get(0).fullAddress())
                .isEqualTo("Calle K Entre 23 Y 25, Havana 10400 Cuba");
        assertThat(iberostar.listedDate()).isEqualTo(Instant.parse("2025-07-14T00:00:00Z"));
    }

    @Test
    void shouldAddAlsoKnownAsParagraphToPropertyAbove() throws Exception {
        List<SanctionedEntity> entities = accommodations();

        assertThat(byName(entities, "Hotel Sevilla Affiliated by Melia").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Hotel Sevilla Habana Affiliated by Meliá");
        assertThat(byName(entities, "Ocean Casa del Mar").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Roc Casa del Mar");
        assertThat(byName(entities, "Ocean Casa del Mar").listedDate())
                .isEqualTo(Instant.parse("2020-09-28T00:00:00Z"));
    }

    @Test
    void shouldNoteCasaMarkersWhenAddressEndsWithThem() throws Exception {
        List<SanctionedEntity> entities = accommodations();

        SanctionedEntity casa = byName(entities, "Casa 117 Mirador del Mar");
        assertThat(casa.remarks()).startsWith("Marketed as a casa");
        assertThat(casa.addresses().get(0).fullAddress())
                .isEqualTo("Calle 12 E/ 1ra y 3ra Santa María, Habana, Cuba 10 400");
        assertThat(byName(entities, "Casa Vida Luxury Holidays").remarks())
                .startsWith("A casa particular");
        assertThat(byName(entities, "Hotel Villa Cabo de San Antonio").remarks()).isNull();
    }

    private static SanctionedEntity byName(List<SanctionedEntity> entities, String name) {
        return entities.stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No entity named " + name));
    }

    private static List<SanctionedEntity> restricted() throws IOException {
        return UsStateCubaProvider.parseRestricted(read("/us_state_cuba_restricted_sample.html"));
    }

    private static List<SanctionedEntity> accommodations() throws IOException {
        return UsStateCubaProvider.parseAccommodations(
                read("/us_state_cuba_accommodations_sample.html"));
    }

    private static String read(String resource) throws IOException {
        try (InputStream in = UsStateCubaProviderTest.class.getResourceAsStream(resource)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
