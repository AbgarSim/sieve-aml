package dev.sieve.ingest.nbim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityLink;
import dev.sieve.core.model.EntityType;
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
import java.util.List;
import org.junit.jupiter.api.Test;

class NoNbimExclusionsProviderTest {

    private static final NoNbimExclusionsProvider PROVIDER =
            new NoNbimExclusionsProvider(
                    URI.create("http://localhost/exclusion-of-companies/"),
                    HttpClient.newHttpClient());

    // The introduction and table of the real NBIM page (read 2026-12-19): the header and nine of
    // its 201 rows.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                NoNbimExclusionsProviderTest.class.getResourceAsStream(
                        "/no_nbim_exclusions_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    @Test
    void shouldReadEveryCompanyWhenTableIsComplete() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "Aboitiz Power Corp",
                        "Adani Green Energy",
                        "AES Andes SA",
                        "Airbus SE",
                        "Berkshire Hathaway Energy Co",
                        "Duke Energy Corp",
                        "Zijin Mining Group Co Ltd",
                        "ZTE Corp",
                        "Zuari Agro Chemicals Ltd");
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all).allSatisfy(e -> assertThat(e.id()).startsWith("no-nbim-"));
        assertThat(all).allSatisfy(e -> assertThat(e.entityType()).isEqualTo(EntityType.ENTITY));
    }

    @Test
    void shouldMapExclusionWithAnnouncementLink() throws Exception {
        SanctionedEntity e = sample().get(0);
        assertThat(e.listSource()).isEqualTo(ListSource.NO_NBIM_EXCLUSIONS);
        assertThat(e.remarks())
                .isEqualTo(
                        "Excluded by Norges Bank; criterion: Production of coal or coal-based"
                                + " energy (Product-based); published 2016-04-14");
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2016-04-14T00:00:00Z"));
        assertThat(e.links())
                .extracting(EntityLink::url)
                .containsExactly(
                        "https://www.nbim.no/en/news-and-insights/the-press/press-releases/2016/"
                                + "first-coal-exclusions-from-the-government-pension-fund-global/");
        assertThat(e.topics()).containsExactly(RiskTopic.DEBARMENT);
        assertThat(sample().get(1).links()).isEmpty();
    }

    @Test
    void shouldKeepFormerNameAsAliasAndOtherNotesAsRemarks() throws Exception {
        List<SanctionedEntity> all = sample();
        assertThat(all.get(3).aliases())
                .extracting(NameInfo::fullName, NameInfo::nameType)
                .containsExactly(tuple("EADS NV", NameType.FKA));
        assertThat(all.get(5).aliases()).isEmpty();
        assertThat(all.get(5).remarks())
                .endsWith(
                        "\nIncl. subsidiaries Duke Energy Carolinas LLC, Duke Energy Progress LLC"
                                + " and Progress Energy Inc");
        assertThat(all.get(4).remarks()).startsWith("Placed under observation by Norges Bank");
    }

    @Test
    void shouldFailWhenPageHasNoCompanyTable() {
        byte[] page = "<html><body><p>Not found</p></body></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PROVIDER.parseResponse(page))
                .isInstanceOf(ListIngestionException.class);
    }
}
