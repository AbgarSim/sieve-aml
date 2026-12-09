package dev.sieve.ingest.il;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class IlCryptoSeizureParserTest {

    private static final Instant NOW = Instant.parse("2026-12-09T00:00:00Z");

    @Test
    void shouldLinkWalletsToTheHoldersTheOrdersName() throws Exception {
        Map<String, SanctionedEntity> byId = parseAll();

        assertThat(byId).hasSize(7);
        assertThat(byId.values()).allMatch(e -> e.listSource() == ListSource.IL_NBCTF_CRYPTO);

        SanctionedEntity tron = byId.get("il-crypto-TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC");
        assertThat(tron.entityType()).isEqualTo(EntityType.CRYPTO_WALLET);
        assertThat(tron.primaryName().fullName()).isEqualTo("TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC");
        assertThat(tron.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.CRYPTO_ADDRESS);
                            assertThat(id.remarks()).isEqualTo("USDT (TRON)");
                        });
        assertThat(tron.relations())
                .containsExactly(
                        new Relation(
                                RelationType.LINKED,
                                "il-crypto-holder-op-1",
                                "holder",
                                null,
                                null,
                                null));
        assertThat(tron.topics()).containsExactly(RiskTopic.SANCTION);
        assertThat(tron.lastUpdated()).isEqualTo(Instant.parse("2026-11-22T09:00:00Z"));

        SanctionedEntity holder = byId.get("il-crypto-holder-op-1");
        assertThat(holder.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(holder.datesOfBirth()).containsExactly(LocalDate.of(2003, 7, 26));
        assertThat(holder.identifiers())
                .extracting(i -> i.type() + ":" + i.value())
                .containsExactly("NATIONAL_ID:2000712506");
        assertThat(holder.relations())
                .extracting(Relation::type, Relation::targetId)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                RelationType.OWNERSHIP, "il-crypto-962788680555"),
                        org.assertj.core.groups.Tuple.tuple(
                                RelationType.OWNERSHIP,
                                "il-crypto-TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC"));
        assertThat(holder.remarks())
                .contains("holder of 2 seized cryptocurrency wallets")
                .contains("temporarily designated on 2026-04-29");
    }

    @Test
    void shouldNameExchangeAccountsByExchange() throws Exception {
        SanctionedEntity account = parseAll().get("il-crypto-962788680555");

        assertThat(account.primaryName().fullName()).isEqualTo("Binance account 962788680555");
        assertThat(account.identifiers().get(0).value()).isEqualTo("962788680555");
        assertThat(account.identifiers().get(0).remarks()).isEqualTo("Binance account");
        assertThat(account.relations()).hasSize(2);
        assertThat(account.remarks())
                .startsWith("Account at an exchange ordered seized by Israel (NBCTF)")
                .contains("TAWFIQ MOHAMMAD TAWFIQ BAYARI, Bilal Sabi");
    }

    @Test
    void shouldKeepWalletsWhoseOrderNamesNoHolderWithoutALink() throws Exception {
        SanctionedEntity orphan = parseAll().get("il-crypto-TGN9S92YLBCiCCH5XuKpdDTHwACZL3e1jr");

        assertThat(orphan.relations()).isEmpty();
        assertThat(orphan.remarks()).endsWith("the published order names no holder");
    }

    @Test
    void shouldKeepTheAddressTagAndMarkCancelledDesignations() throws Exception {
        Map<String, SanctionedEntity> byId = parseAll();

        SanctionedEntity xrp =
                byId.get("il-crypto-rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh-Address-tag-102334770");
        assertThat(xrp.identifiers().get(0).value())
                .isEqualTo("rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh (Address tag 102334770)");

        SanctionedEntity org = byId.get("il-crypto-holder-org-1");
        assertThat(org.entityType()).isEqualTo(EntityType.ORGANIZATION);
        assertThat(org.primaryName().fullName()).isEqualTo("חברת אלמתחדון לחלפנות");
        assertThat(org.aliases())
                .extracting(n -> n.fullName())
                .containsExactly("Al-Mutahidun Exchange");

        SanctionedEntity cancelled = byId.get("il-crypto-holder-op-2");
        assertThat(cancelled.topics()).containsExactly(RiskTopic.SANCTION_LINKED);
        assertThat(cancelled.remarks()).contains("cancelled the designation on 2026-10-01");
    }

    @Test
    void shouldKeepHolderNamesWhenDetailsAreUnavailable() throws Exception {
        List<SanctionedEntity> entities =
                IlCryptoSeizureParser.parse(read("il_crypto_wallets_sample.json"), null, null, NOW);

        SanctionedEntity org =
                entities.stream()
                        .filter(e -> e.id().equals("il-crypto-holder-org-1"))
                        .findFirst()
                        .orElseThrow();
        assertThat(org.primaryName().fullName()).isEqualTo("חברת אלמתחדון לחלפנות");
        assertThat(org.lastUpdated()).isEqualTo(NOW);
    }

    @Test
    void shouldFailWhenTheResponseHasNoItems() {
        assertThatThrownBy(
                        () ->
                                IlCryptoSeizureParser.parse(
                                        "{\"total\":0}".getBytes(StandardCharsets.UTF_8),
                                        null,
                                        null,
                                        NOW))
                .isInstanceOf(ListIngestionException.class);
    }

    private static Map<String, SanctionedEntity> parseAll() throws Exception {
        return IlCryptoSeizureParser.parse(
                        read("il_crypto_wallets_sample.json"),
                        read("il_crypto_operatives_sample.json"),
                        read("il_crypto_organisations_sample.json"),
                        NOW)
                .stream()
                .collect(Collectors.toMap(SanctionedEntity::id, Function.identity()));
    }

    private static byte[] read(String name) throws IOException {
        try (InputStream in = IlCryptoSeizureParserTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }
}
