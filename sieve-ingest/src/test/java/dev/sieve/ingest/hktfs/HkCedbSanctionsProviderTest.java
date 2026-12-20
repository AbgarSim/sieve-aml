package dev.sieve.ingest.hktfs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HkCedbSanctionsProviderTest {

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = HkCedbSanctionsProviderTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    // Five records each of the real dprk.xml and isil_and_al_qaida.xml, fetched 2026-12-20.
    private static List<SanctionedEntity> sample() throws Exception {
        return HkCedbSanctionsProvider.parse(
                List.of(
                        resource("hk_cedb_sanctions_dprk_sample.xml"),
                        resource("hk_cedb_sanctions_isil_sample.xml")));
    }

    private static Map<String, SanctionedEntity> byId() throws Exception {
        return sample().stream()
                .collect(Collectors.toMap(SanctionedEntity::id, Function.identity()));
    }

    @Test
    void shouldReadEveryRecordWhenFilesAreParsedTogether() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly(
                        "hk-tfs-kpi.001",
                        "hk-tfs-kpi.002",
                        "hk-tfs-kpi.003",
                        "hk-tfs-kpe.001",
                        "hk-tfs-kpe.002",
                        "hk-tfs-qdi.001",
                        "hk-tfs-qdi.002",
                        "hk-tfs-qdi.431",
                        "hk-tfs-qde.001",
                        "hk-tfs-qde.002");
    }

    @Test
    void shouldKeepRecordOnceWhenItAppearsInTwoFiles() throws Exception {
        byte[] dprk = resource("hk_cedb_sanctions_dprk_sample.xml");
        assertThat(HkCedbSanctionsProvider.parse(List.of(dprk, dprk))).hasSize(5);
    }

    @Test
    void shouldReadPersonWhenListedUnderDprkRegime() throws Exception {
        SanctionedEntity e = byId().get("hk-tfs-kpi.001");
        assertThat(e.listSource()).isEqualTo(ListSource.HK_CEDB_SANCTIONS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("YUN HO-JIN");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("Yun Ho-chin");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1944, 10, 13));
        assertThat(e.nationalities()).containsExactly("Democratic People's Republic of Korea");
        assertThat(e.addresses())
                .extracting(Address::fullAddress)
                .containsExactly("Pyongyang, Democratic People's Republic of Korea");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2009-07-16T00:00:00Z"));
        assertThat(e.remarks()).startsWith("Designation: Director of Namchongang Trading");
        assertThat(e.programs()).extracting(SanctionsProgram::code).containsExactly("HK-DPRK");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldReadYearOfBirthWhenNoFullDate() throws Exception {
        assertThat(byId().get("hk-tfs-kpi.002").datesOfBirth())
                .containsExactly(LocalDate.of(1938, 1, 1));
    }

    @Test
    void shouldReadDocumentsTitleGenderAndOriginalScript() throws Exception {
        SanctionedEntity e = byId().get("hk-tfs-qdi.431");
        assertThat(e.primaryName().fullName()).isEqualTo("SANAULLAH GHAFARI");
        assertThat(e.primaryName().title()).isEqualTo("Dr.");
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.aliases()).extracting(NameInfo::fullName).contains("ثناء اللہ غفاری");
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .contains(
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.PASSPORT, "O1503093"),
                        org.assertj.core.groups.Tuple.tuple(IdentifierType.OTHER, "QDi.431"));
        assertThat(e.datesOfBirth())
                .containsExactly(LocalDate.of(1994, 10, 28), LocalDate.of(1990, 5, 24));
        assertThat(e.placesOfBirth())
                .containsExactly("Mir Bacha, Kot District, Kabul Province, Afghanistan");
        assertThat(e.lastUpdated()).isEqualTo(Instant.parse("2026-09-04T00:00:00Z"));
    }

    @Test
    void shouldReadEntityWithAliases() throws Exception {
        SanctionedEntity e = byId().get("hk-tfs-kpe.001");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.primaryName().fullName())
                .isEqualTo("KOREA MINING DEVELOPMENT TRADING CORPORATION");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .contains("CHANGGWANG SINYONG CORPORATION");
        assertThat(e.aliases()).extracting(NameInfo::nameType).contains(NameType.AKA);
    }

    @Test
    void shouldFailWhenRegimeFilesWereNotDownloaded() {
        HkCedbSanctionsProvider provider =
                new HkCedbSanctionsProvider(
                        URI.create("http://localhost/TFSlists/"), HttpClient.newHttpClient());
        assertThatThrownBy(() -> provider.parseResponse(new byte[0]))
                .isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenFileIsNotTheConsolidatedList() {
        assertThatThrownBy(
                        () ->
                                HkCedbSanctionsProvider.parse(
                                        List.of(
                                                "<html><body/></html>"
                                                        .getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(ListIngestionException.class);
    }
}
