package dev.sieve.ingest.tr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrSpkTradingBansProviderTest {

    // Six bans of the real API answer (read 2026-12-18), decision texts shortened to their ends.
    private static byte[] sample() throws Exception {
        try (InputStream in =
                TrSpkTradingBansProviderTest.class.getResourceAsStream(
                        "/tr_spk_trading_bans_sample.json")) {
            return in.readAllBytes();
        }
    }

    @Test
    void shouldGroupBansByName() throws Exception {
        List<SanctionedEntity> all =
                TrSpkTradingBansProvider.parse(sample(), LocalDate.of(2026, 12, 18));
        assertThat(all)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "ORHUN KARTAL",
                        "SUNREA ENERJİ ANONİM ŞİRKETİ",
                        "İLKNUR ŞENYÜZLÜ",
                        "EMİR MÜNİR SARPYENER",
                        "YEŞİM GÜL");
        SanctionedEntity emir = all.get(3);
        assertThat(emir.remarks().lines()).hasSize(2);
        assertThat(emir.remarks())
                .contains("91/2133")
                .contains("until 2028-11-30")
                .contains("PEHOL");
    }

    @Test
    void shouldMapBan() throws Exception {
        List<SanctionedEntity> all =
                TrSpkTradingBansProvider.parse(sample(), LocalDate.of(2026, 12, 18));
        SanctionedEntity e = all.get(0);
        assertThat(e.id()).startsWith("tr-spk-");
        assertThat(e.listSource()).isEqualTo(ListSource.TR_SPK_TRADING_BANS);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.listedDate()).isEqualTo(Instant.parse("2026-12-15T00:00:00Z"));
        assertThat(e.remarks()).contains("until 2027-06-15").contains("(YKGYO)");
        assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
        assertThat(all.get(1).entityType()).isEqualTo(EntityType.ENTITY);
    }

    @Test
    void shouldDropEndedBans() throws Exception {
        assertThat(TrSpkTradingBansProvider.parse(sample(), LocalDate.of(2027, 6, 1)))
                .extracting(e -> e.primaryName().fullName())
                .doesNotContain("YEŞİM GÜL")
                .contains("ORHUN KARTAL");
    }

    @Test
    void shouldFailOnEmptyAnswer() {
        assertThatThrownBy(
                        () ->
                                TrSpkTradingBansProvider.parse(
                                        "[]".getBytes(StandardCharsets.UTF_8), LocalDate.now()))
                .isInstanceOf(ListIngestionException.class);
    }
}
