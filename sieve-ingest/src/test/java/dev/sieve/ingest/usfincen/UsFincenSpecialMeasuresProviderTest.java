package dev.sieve.ingest.usfincen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.LinkKind;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsFincenSpecialMeasuresProviderTest {

    private static final UsFincenSpecialMeasuresProvider PROVIDER =
            new UsFincenSpecialMeasuresProvider(
                    URI.create("http://localhost/special-measures/"), HttpClient.newHttpClient());

    // The measures table of the real FinCEN page (read 2026-12-19): the header, ten of its 41
    // rows (three of them rescinded) and the footnote row.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                UsFincenSpecialMeasuresProviderTest.class.getResourceAsStream(
                        "/us_fincen_special_measures_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldSkipRescindedMeasuresAndFootnotes() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "A7 Network Sub-Agents",
                        "Burma",
                        "CIBanco S.A., Institution de Banca Multiple",
                        "Commercial Bank of Syria",
                        "Democratic People’s Republic of Korea",
                        "H-Pay Service PLC",
                        "Islamic Republic of Iran");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("us-fincen-sm-"));
        assertThat(all).allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
    }

    @Test
    void shouldMapMeasureWithItsStagesAndLinks() throws Exception {
        SanctionedEntity e = sample().get(6);
        assertThat(e.listSource()).isEqualTo(ListSource.US_FINCEN_SPECIAL_MEASURES);
        assertThat(e.remarks())
                .isEqualTo(
                        "FinCEN special measure; Finding: 11/25/2011; Proposed rule: 11/28/2011;"
                                + " Final rule: 10/25/2019");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2011-11-25T00:00:00Z"));
        assertThat(e.links())
                .extracting(EntityLink::url, EntityLink::kind)
                .containsExactly(
                        tuple(
                                "http://www.gpo.gov/fdsys/pkg/FR-2011-11-25/pdf/2011-30332.pdf",
                                LinkKind.LEGAL_ACT),
                        tuple(
                                "http://www.gpo.gov/fdsys/pkg/FR-2011-11-28/pdf/2011-30331.pdf",
                                LinkKind.LEGAL_ACT),
                        tuple(
                                "https://www.fincen.gov/system/files/shared/2019-23697.pdf",
                                LinkKind.LEGAL_ACT));
        assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
    }

    @Test
    void shouldTurnIncludedAndShortNamesIntoAliases() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(3).aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(tuple("Syrian Lebanese Commercial Bank", NameStrength.STRONG));
        assertThat(all.get(2).aliases())
                .extracting(NameInfo::fullName, NameInfo::strength)
                .containsExactly(tuple("CIBanco", NameStrength.WEAK));
        assertThat(all.get(2).links()).hasSize(4);
        assertThat(all.get(1).aliases()).isEmpty();
    }

    @Test
    void shouldFailWhenPageHasNoMeasuresTable() {
        byte[] page = "<html><body><p>Not found</p></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(page))
                .isInstanceOf(ListIngestionException.class);
    }
}
