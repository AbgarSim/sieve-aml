package dev.sieve.core.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class WalletLookupTest {

    private static final String ETH = "0x8576acc5c05d6ce88f4e49bf65bdf0c62f91353c";

    private final SanctionedEntity holder =
            entity(
                    "h1",
                    EntityType.INDIVIDUAL,
                    "Holder One",
                    ETH,
                    List.of(Relation.of(RelationType.OWNERSHIP, "w1")));
    private final SanctionedEntity wallet =
            entity(
                    "w1",
                    EntityType.CRYPTO_WALLET,
                    ETH,
                    ETH,
                    List.of(Relation.of(RelationType.LINKED, "h1")));
    private final SanctionedEntity other =
            entity("o1", EntityType.INDIVIDUAL, "Someone Else", null, List.of());
    private final List<SanctionedEntity> all = List.of(holder, wallet, other);
    private final Map<String, SanctionedEntity> byId =
            all.stream().collect(Collectors.toMap(SanctionedEntity::id, Function.identity()));

    @Test
    void shouldFindTheWalletAndItsHolderWhateverTheCase() {
        WalletLookup.Result result =
                WalletLookup.screen(
                        ETH.toUpperCase().replace("0X", "0x"),
                        all,
                        Optional.empty(),
                        id -> Optional.ofNullable(byId.get(id)));

        assertThat(result.hit()).isTrue();
        assertThat(result.matches()).extracting(SanctionedEntity::id).containsExactly("w1", "h1");
        assertThat(result.holders()).isEmpty();
    }

    @Test
    void shouldReturnHoldersThatDoNotCarryTheAddressThemselves() {
        SanctionedEntity bareHolder =
                entity("h1", EntityType.INDIVIDUAL, "Holder One", null, List.of());
        WalletLookup.Result result =
                WalletLookup.screen(
                        ETH,
                        List.of(bareHolder, wallet),
                        Optional.empty(),
                        id -> Optional.of(bareHolder));

        assertThat(result.matches()).extracting(SanctionedEntity::id).containsExactly("w1");
        assertThat(result.holders()).extracting(SanctionedEntity::id).containsExactly("h1");
    }

    @Test
    void shouldNotMatchANearlyIdenticalAddress() {
        String nearly = ETH.substring(0, ETH.length() - 1) + "d";
        WalletLookup.Result result =
                WalletLookup.screen(nearly, all, Optional.empty(), id -> Optional.empty());

        assertThat(result.hit()).isFalse();
        assertThat(result.chain()).startsWith("EVM");
    }

    @Test
    void shouldRespectTheSourceFilter() {
        WalletLookup.Result result =
                WalletLookup.screen(
                        ETH,
                        all,
                        Optional.of(Set.of(ListSource.UN_CONSOLIDATED)),
                        id -> Optional.empty());

        assertThat(result.hit()).isFalse();
    }

    @Test
    void shouldRejectABlankAddress() {
        assertThatThrownBy(
                        () ->
                                WalletLookup.screen(
                                        " ", all, Optional.empty(), id -> Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static SanctionedEntity entity(
            String id, EntityType type, String name, String address, List<Relation> relations) {
        return new SanctionedEntity(
                id,
                type,
                ListSource.OFAC_SDN,
                new NameInfo(
                        name, null, null, null, null, NameType.PRIMARY, NameStrength.STRONG, null),
                List.of(),
                List.of(),
                address == null
                        ? List.of()
                        : List.of(
                                new Identifier(
                                        IdentifierType.CRYPTO_ADDRESS, address, null, "ETH")),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                List.of(),
                null,
                null,
                Set.of(RiskTopic.SANCTION),
                relations);
    }
}
