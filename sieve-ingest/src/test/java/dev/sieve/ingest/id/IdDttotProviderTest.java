package dev.sieve.ingest.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class IdDttotProviderTest {

    private static final IdDttotProvider PROVIDER =
            new IdDttotProvider(
                    URI.create("http://localhost/dttot.html"), HttpClient.newHttpClient());

    private static byte[] resource(String name) throws Exception {
        try (InputStream in = IdDttotProviderTest.class.getResourceAsStream("/id/" + name)) {
            return in.readAllBytes();
        }
    }

    // Seven rows of the real PPATK workbook (2026-11-25 update, read 2026-12-17).
    private static Map<String, SanctionedEntity> sample() throws Exception {
        return PROVIDER.parseResponse(resource("dttot_sample.xlsx")).stream()
                .collect(Collectors.toMap(SanctionedEntity::id, Function.identity()));
    }

    @Test
    void shouldFindExcelLinkOnPage() throws Exception {
        String page = new String(resource("dttot_page.html"), StandardCharsets.UTF_8);
        assertThat(IdDttotProvider.excelLink(page))
                .isEqualTo("https://ppatk.go.id/backend/assets/uploads/20261125081749.xlsx");
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        assertThat(sample())
                .containsOnlyKeys(
                        "id-dttot-ilq-308",
                        "id-dttot-idd-032",
                        "id-dttot-edd-007",
                        "id-dttot-ilt-125",
                        "id-dttot-elq-052",
                        "id-dttot-ilq-81",
                        "id-dttot-ilq-306");
    }

    @Test
    void shouldSplitAliasesAndReadPerson() throws Exception {
        SanctionedEntity e = sample().get("id-dttot-ilq-308");
        assertThat(e.listSource()).isEqualTo(ListSource.ID_DTTOT);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("HAMIDAH NABAGALA");
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("NABAGGALA", "NABAGGAKA", "HAMIDA", "HAMIDAH");
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1996, 3, 9));
        assertThat(e.placesOfBirth()).containsExactly("Uganda");
        assertThat(e.nationalities()).containsExactly("Uganda");
        assertThat(e.remarks()).startsWith("Densus code: ILQ-308").contains("ISIL");
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldTakeNikAndReadDomesticEntry() throws Exception {
        SanctionedEntity e = sample().get("id-dttot-idd-032");
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                IdentifierType.NATIONAL_ID, "6402064205820003"));
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("UMM ZAHRA");
    }

    @Test
    void shouldReadOrganisationWithTaxNumberAndAddresses() throws Exception {
        SanctionedEntity e = sample().get("id-dttot-edd-007");
        assertThat(e.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(e.identifiers()).extracting(Identifier::type).contains(IdentifierType.TAX_ID);
        assertThat(e.addresses()).hasSize(3);
        assertThat(e.datesOfBirth()).isEmpty();
    }

    @Test
    void shouldReadYearOnlyAndSeveralDates() throws Exception {
        assertThat(sample().get("id-dttot-ilt-125").datesOfBirth())
                .containsExactly(LocalDate.of(1962, 1, 1));
        assertThat(sample().get("id-dttot-ilq-306").datesOfBirth())
                .containsExactly(LocalDate.of(1974, 7, 1), LocalDate.of(1973, 1, 1));
        assertThat(sample().get("id-dttot-ilq-306").nationalities())
                .containsExactly("Irak", "Suriah");
        assertThat(sample().get("id-dttot-ilq-81").nationalities())
                .containsExactly("Jerman", "Maroko");
    }

    @Test
    void shouldIgnoreZeroDates() {
        assertThat(IdDttotProvider.date("00/00/0000")).isNull();
        assertThat(IdDttotProvider.items("- Mali\n- Alzajair\t"))
                .containsExactly("Mali", "Alzajair");
    }

    @Test
    void shouldFailWhenHeaderIsMissing() {
        assertThatThrownBy(() -> PROVIDER.parseResponse(new byte[] {1, 2, 3}))
                .isInstanceOf(ListIngestionException.class);
    }
}
