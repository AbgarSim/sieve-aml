package dev.sieve.ingest.ussam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class SamExclusionsProviderTest {

    private static final String HEADER =
            "\"Classification\",\"Name\",\"Prefix\",\"First\",\"Middle\",\"Last\",\"Suffix\","
                    + "\"Address 1\",\"Address 2\",\"Address 3\",\"Address 4\",\"City\","
                    + "\"State / Province\",\"Country\",\"Zip Code\",\"Open Data Flag\","
                    + "\"Blank (Deprecated)\",\"Unique Entity ID\",\"Exclusion Program\","
                    + "\"Excluding Agency\",\"CT Code\",\"Exclusion Type\",\"Additional Comments\","
                    + "\"Active Date\",\"Termination Date\",\"Record Status\",\"Cross-Reference\","
                    + "\"SAM Number\",\"CAGE\",\"NPI\",\"Creation_Date\"\r\n";

    private static final String CSV =
            HEADER
                    + "\"Individual\",\"\",\"Dr.\",\"Jane\",\"Q\",\"Example\",\"Jr.\","
                    + "\"1 Main St\",\"\",\"\",\"\",\"Springfield\",\"IL\",\"USA\",\"62701\","
                    + "\"Y\",\"\",\"\",\"Reciprocal\",\"HHS\",\"\",\"Prohibition/Restriction\","
                    + "\"Excluded under \"\"1128(b)(4)\"\"\nsee file\",\"2024-03-01\","
                    + "\"Indefinite\",\"\",\"\",\"S4MR3R7A1\",\"\",\"1234567890\","
                    + "\"2024-03-02\"\r\n"
                    + "\"Firm\",\"EXAMPLE SUPPLY, LLC\",\"\",\"\",\"\",\"\",\"\",\"PO Box 9\","
                    + "\"\",\"\",\"\",\"Norfolk\",\"VA\",\"USA\",\"23501\",\"Y\",\"\","
                    + "\"ABCDEFGH1234\",\"Procurement\",\"NAVY\",\"\",\"Ineligible (Proceedings"
                    + " Completed)\",\"\",\"2025-06-10\",\"2028-06-10\",\"\",\"(also EXAMPLE"
                    + " SUPPLY CO)\",\"S4MR3R7B2\",\"1AB23\",\"0000000000\",\"2025-06-10\"\r\n"
                    + "\"Firm\",\"OLD WORKS INC\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\","
                    + "\"\",\"\",\"\",\"USA\",\"\",\"Y\",\"\",\"\",\"Procurement\",\"GSA\","
                    + "\"\",\"Ineligible (Proceedings Completed)\",\"\",\"2019-01-01\","
                    + "\"2022-01-01\",\"\",\"\",\"S4MR3R7C3\",\"\",\"\",\"2019-01-01\"\r\n"
                    + "\"Vessel\",\"SEA EXAMPLE\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\","
                    + "\"\",\"\",\"\",\"\",\"Y\",\"\",\"\",\"Reciprocal\",\"TREAS-OFAC\",\"\","
                    + "\"Prohibition/Restriction\",\"\",\"2023-05-05\",\"Indefinite\",\"\","
                    + "\"\",\"S4MR3R7D4\",\"\",\"\",\"2023-05-05\"\r\n";

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    private static List<SanctionedEntity> parse() throws Exception {
        return SamExclusionsProvider.parseCsv(
                new ByteArrayInputStream(CSV.getBytes(StandardCharsets.UTF_8)), TODAY);
    }

    @Test
    void shouldReadExclusionsInForceAndDropEndedOnes() throws Exception {
        List<SanctionedEntity> entities = parse();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("sam-s4mr3r7a1", "sam-s4mr3r7b2", "sam-s4mr3r7d4");
        assertThat(entities)
                .extracting(SanctionedEntity::entityType)
                .containsExactly(EntityType.INDIVIDUAL, EntityType.COMPANY, EntityType.VESSEL);
        assertThat(entities)
                .allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT));
    }

    @Test
    void shouldBuildPeoplesNamesAndKeepQuotedLineBreaks() throws Exception {
        SanctionedEntity person = parse().get(0);

        assertThat(person.primaryName().fullName()).isEqualTo("Jane Q Example Jr.");
        assertThat(person.primaryName().familyName()).isEqualTo("Example");
        assertThat(person.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1234567890");
        assertThat(person.remarks())
                .contains("Excluded by HHS from 2024-03-01 indefinitely")
                .contains("Excluded under \"1128(b)(4)\"\nsee file");
        assertThat(person.addresses().get(0).fullAddress())
                .isEqualTo("1 Main St, Springfield, IL, 62701, USA");
        assertThat(person.listedDate())
                .isEqualTo(LocalDate.of(2024, 3, 1).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    @Test
    void shouldReadCompanyIdentifiersAndProgram() throws Exception {
        SanctionedEntity firm = parse().get(1);

        assertThat(firm.primaryName().fullName()).isEqualTo("EXAMPLE SUPPLY, LLC");
        assertThat(firm.identifiers())
                .extracting(Identifier::value)
                .containsExactly("ABCDEFGH1234", "1AB23");
        assertThat(firm.programs().get(0).code()).isEqualTo("SAM Procurement");
        assertThat(firm.remarks()).contains("to 2028-06-10").contains("(also EXAMPLE SUPPLY CO)");
    }

    @Test
    void shouldPickTheNewestExtract() {
        String json =
                "{\"_embedded\":{\"customS3ObjectSummaryList\":["
                        + "{\"key\":\"Exclusions/Public V2/SAM_Exclusions_Public_Extract_V2_26349.ZIP\"},"
                        + "{\"key\":\"Exclusions/Public V2/SAM_Exclusions_Public_Extract_V2_26350.ZIP\"},"
                        + "{\"key\":\"Exclusions/Public V2/readme.txt\"}]}}";

        assertThat(SamExclusionsProvider.newestExtract(json))
                .isEqualTo("Exclusions/Public V2/SAM_Exclusions_Public_Extract_V2_26350.ZIP");
    }

    @Test
    void shouldUnzipTheExtract() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("SAM_Exclusions_Public_Extract_V2_26350.CSV"));
            zip.write(CSV.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        SamExclusionsProvider provider =
                new SamExclusionsProvider(
                        URI.create("http://localhost/api"),
                        HttpClient.newHttpClient(),
                        Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC));

        assertThat(provider.parseResponse(bytes.toByteArray())).hasSize(3);
    }

    @Test
    void shouldRejectAnUnexpectedHeader() {
        assertThatThrownBy(
                        () ->
                                SamExclusionsProvider.parseCsv(
                                        new ByteArrayInputStream(
                                                "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)),
                                        TODAY))
                .isInstanceOf(ListIngestionException.class);
    }
}
