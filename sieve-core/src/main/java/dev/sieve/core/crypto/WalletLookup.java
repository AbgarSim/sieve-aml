package dev.sieve.core.crypto;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.SanctionedEntity;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Screens a wallet address on its own: an exact match, after {@link CryptoAddresses#normalize}, on
 * the crypto address identifiers of listed records. A near-identical address is a different wallet,
 * so there is no fuzzy matching.
 *
 * <p>A hit is a wallet record for the address, or a record that lists the address among its own
 * identifiers (OFAC keeps the address on the holder too). For each wallet hit the lookup also
 * returns the records the wallet is linked to, which are the holders the list names.
 */
public final class WalletLookup {

    private WalletLookup() {}

    /**
     * The result of screening one address.
     *
     * @param address the address as given
     * @param normalizedAddress the address as compared
     * @param chain the chain guessed from the address format
     * @param matches records carrying the address, wallets first
     * @param holders records the matched wallets are linked to, such as their holders
     */
    public record Result(
            String address,
            String normalizedAddress,
            String chain,
            List<SanctionedEntity> matches,
            List<SanctionedEntity> holders) {

        /**
         * Tells whether the address is on a list.
         *
         * @return {@code true} when at least one record carries it
         */
        public boolean hit() {
            return !matches.isEmpty();
        }
    }

    /**
     * Screens an address against records.
     *
     * @param address the address to screen
     * @param entities the records to search
     * @param sources optional restriction to some lists
     * @param byId resolves a record id to the record, for the holders of matched wallets
     * @return the result, never {@code null}
     */
    public static Result screen(
            String address,
            Collection<SanctionedEntity> entities,
            Optional<Set<ListSource>> sources,
            Function<String, Optional<SanctionedEntity>> byId) {
        Objects.requireNonNull(address, "address must not be null");
        String key = CryptoAddresses.normalize(address);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Address must not be blank");
        }
        List<SanctionedEntity> matches = new ArrayList<>();
        for (SanctionedEntity entity : entities) {
            if (sources.isPresent() && !sources.get().contains(entity.listSource())) {
                continue;
            }
            if (carries(entity, key)) {
                matches.add(entity);
            }
        }
        matches.sort(
                Comparator.comparing(
                                (SanctionedEntity e) -> e.entityType() != EntityType.CRYPTO_WALLET)
                        .thenComparing(SanctionedEntity::id));

        Map<String, SanctionedEntity> holders = new LinkedHashMap<>();
        Set<String> matchedIds =
                matches.stream()
                        .map(SanctionedEntity::id)
                        .collect(java.util.stream.Collectors.toSet());
        for (SanctionedEntity match : matches) {
            if (match.entityType() != EntityType.CRYPTO_WALLET) {
                continue;
            }
            for (Relation relation : match.relations()) {
                String target = relation.targetId();
                if (matchedIds.contains(target) || holders.containsKey(target)) {
                    continue;
                }
                byId.apply(target).ifPresent(h -> holders.put(target, h));
            }
        }
        return new Result(
                address,
                key,
                CryptoAddresses.chain(address),
                List.copyOf(matches),
                List.copyOf(holders.values()));
    }

    /**
     * Tells whether a record carries an address among its crypto address identifiers.
     *
     * @param entity the record
     * @param normalizedAddress an address already passed through {@link CryptoAddresses#normalize}
     * @return {@code true} when it does
     */
    public static boolean carries(SanctionedEntity entity, String normalizedAddress) {
        for (Identifier id : entity.identifiers()) {
            if (id.type() == IdentifierType.CRYPTO_ADDRESS
                    && CryptoAddresses.normalize(id.value()).equals(normalizedAddress)) {
                return true;
            }
        }
        return false;
    }
}
