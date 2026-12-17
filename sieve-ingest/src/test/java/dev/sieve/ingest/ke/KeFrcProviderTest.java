package dev.sieve.ingest.ke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class KeFrcProviderTest {

    private static final KeFrcProvider PROVIDER =
            new KeFrcProvider(URI.create("http://localhost/ke.xlsx"), HttpClient.newHttpClient());

    // Three rows of the real FRC workbook (2026-12-17).
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                KeFrcProviderTest.class.getResourceAsStream("/ke/ke_frc_sample.xlsx")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryRow() throws Exception {
        assertThat(sample())
                .extracting(SanctionedEntity::id)
                .containsExactly("ke-frc-kei.001", "ke-frc-kei.005", "ke-frc-kei.006");
    }

    @Test
    void shouldMapPersonDetails() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.KE_FRC);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("VIOLET KEMUNTO OMWOYO");
        assertThat(e.primaryName().title()).isNull();
        assertThat(e.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("DR. FATUMA MUKHTAR", "DIJE", "KHADIJA MAHMOUD", "MARIAM KEMUNTO");
        assertThat(e.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                IdentifierType.NATIONAL_ID, "29733620"));
        assertThat(e.gender()).isEqualTo(Gender.FEMALE);
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1990, 1, 13));
        assertThat(e.placesOfBirth()).containsExactly("Gatundu North");
        assertThat(e.nationalities()).containsExactly("KENYAN");
        assertThat(e.addresses())
                .singleElement()
                .satisfies(a -> assertThat(a.fullAddress()).isEqualTo("Somalia"));
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-02-04T00:00:00Z"));
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
        assertThat(e.remarks()).contains("Al-Shabaab");
    }

    @Test
    void shouldKeepAlternativeBirthDateAndPassport() throws Exception {
        SanctionedEntity e = sample().get(1);
        assertThat(e.datesOfBirth())
                .containsExactly(LocalDate.of(1993, 3, 16), LocalDate.of(1992, 1, 13));
        assertThat(e.identifiers())
                .extracting(Identifier::type)
                .containsExactly(IdentifierType.NATIONAL_ID, IdentifierType.PASSPORT);
        assertThat(e.nationalities()).containsExactly("UGANDAN");
    }

    @Test
    void shouldTreatNotApplicableAsEmpty() throws Exception {
        SanctionedEntity e = sample().get(2);
        assertThat(e.aliases()).isEmpty();
        assertThat(e.placesOfBirth()).isEmpty();
        assertThat(e.addresses()).isEmpty();
        assertThat(e.identifiers())
                .extracting(Identifier::type)
                .containsExactly(IdentifierType.PASSPORT);
    }

    @Test
    void shouldFailWhenHeaderIsMissing() throws Exception {
        byte[] empty;
        try (XSSFWorkbook wb = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet().createRow(0).createCell(0).setCellValue("Name");
            wb.write(out);
            empty = out.toByteArray();
        }
        assertThatThrownBy(() -> PROVIDER.parseResponse(empty))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("layout changed");
    }
}
