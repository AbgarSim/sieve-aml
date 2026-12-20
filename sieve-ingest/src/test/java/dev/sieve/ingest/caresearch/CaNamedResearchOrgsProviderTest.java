package dev.sieve.ingest.caresearch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Address;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CaNamedResearchOrgsProviderTest {

    private final CaNamedResearchOrgsProvider provider =
            new CaNamedResearchOrgsProvider(
                    URI.create("http://localhost"), HttpClient.newHttpClient());

    @Test
    void shouldReadEveryOrganisationWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities).hasSize(10);
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .startsWith(
                        "A.A. Kharkevich Institute for Information Transmission Problems, IITP,"
                                + " Russian Academy of Sciences",
                        "Academy of Military Medical Sciences",
                        "Aerospace Research Institute")
                .endsWith("48th Central Scientific Research Institute");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("ca-nro-[0-9a-f]{12}");
                            assertThat(e.listSource()).isEqualTo(ListSource.CA_NAMED_RESEARCH_ORGS);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.topics()).containsExactly(RiskTopic.EXPORT_CONTROL);
                            assertThat(e.programs().get(0).code()).isEqualTo("CA STRAC NRO");
                            assertThat(e.lastUpdated())
                                    .isEqualTo(Instant.parse("2024-04-18T00:00:00Z"));
                        });
        assertThat(entities).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
    }

    @Test
    void shouldReadCountryWhenItFollowsTheName() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities.get(0).addresses())
                .extracting(Address::country)
                .containsExactly("Russia");
        assertThat(entities.get(1).addresses())
                .extracting(Address::country)
                .containsExactly("People’s Republic of China");
        assertThat(entities.get(2).addresses())
                .extracting(Address::country)
                .containsExactly("Iran");
    }

    @Test
    void shouldSplitAliasesWhenTheyAreSeparatedBySemicolons() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities.get(0).aliases()).isEmpty();
        assertThat(entities.get(1).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("AMMS");
        SanctionedEntity medical = entities.get(3);
        assertThat(medical.primaryName().fullName()).isEqualTo("Air Force Medical University");
        assertThat(medical.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly(
                        "Air Force Military Medical University",
                        "Fourth Military Medical University",
                        "Fourth Medical University");
        assertThat(entities.get(9).aliases())
                .extracting(NameInfo::fullName)
                .hasSize(10)
                .contains("Zargorsk Institute", "48th TsNII Kirov");
    }

    @Test
    void shouldFailWhenThePageListsNoOrganisations() {
        byte[] html =
                "<html><body><p>Nothing here</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> provider.parseResponse(html))
                .isInstanceOf(ListIngestionException.class);
    }

    private List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in =
                getClass().getResourceAsStream("/ca_named_research_orgs_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
