package dev.sieve.ingest.ukinvban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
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

class UkInvestmentBansProviderTest {

    private final UkInvestmentBansProvider provider =
            new UkInvestmentBansProvider(
                    URI.create("http://localhost"), HttpClient.newHttpClient());

    @Test
    void shouldReadEveryRowWhenParsingTheSample() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities).hasSize(11);
        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .startsWith("uk-invban-13119", "uk-invban-13081", "uk-invban-13120")
                .endsWith("uk-invban-13080");
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .startsWith("GAZPROM NEFT", "GAZPROMBANK", "OPK OBORONPROM", "PJSC SBERBANK")
                .contains("URALVAGONZAVOD", "VNESHECONOMBANK", "VTB BANK");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.listSource()).isEqualTo(ListSource.UK_INVESTMENT_BANS);
                            assertThat(e.entityType()).isEqualTo(EntityType.ORGANIZATION);
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                            assertThat(e.programs().get(0).code()).isEqualTo("UK RUS FIR");
                            assertThat(e.lastUpdated())
                                    .isEqualTo(Instant.parse("2026-02-24T17:56:40Z"));
                        });
    }

    @Test
    void shouldKeepBracketedNameAsAliasWhenTheRowHasOne() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities.get(3).aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("PUBLIC JOINT-STOCK COMPANY SBERBANK");
        assertThat(entities.get(9).aliases()).extracting(NameInfo::fullName).containsExactly("VEB");
        assertThat(entities.get(0).aliases()).isEmpty();
    }

    @Test
    void shouldKeepUkSanctionsListIdWhenTheRowGivesOne() throws Exception {
        List<SanctionedEntity> entities = parseSample();

        assertThat(entities.get(0).identifiers())
                .extracting(Identifier::value)
                .containsExactly("RUS2383");
        assertThat(entities.get(0).remarks())
                .isEqualTo("Historic group ID 13119; also on the UK Sanctions List as RUS2383");
        assertThat(entities.get(2).identifiers()).isEmpty();
        assertThat(entities.get(2).remarks()).isEqualTo("Historic group ID 13120");
    }

    @Test
    void shouldFailWhenThePageHasNoTable() {
        byte[] html = "<html><body><p>Moved</p></body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> provider.parseResponse(html))
                .isInstanceOf(ListIngestionException.class);
    }

    private List<SanctionedEntity> parseSample() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/gb_hmt_invbans_sample.html")) {
            return provider.parseResponse(in.readAllBytes());
        }
    }
}
