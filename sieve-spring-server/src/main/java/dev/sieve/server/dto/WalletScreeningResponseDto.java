package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * Outbound DTO for a wallet address screening.
 *
 * @param address the address as given
 * @param normalizedAddress the address as compared
 * @param chain the chain guessed from the address format, a hint only
 * @param listed whether any list carries the address
 * @param totalMatches number of records carrying the address
 * @param screenedAt when the screening ran
 * @param matches records carrying the address, wallets first
 * @param linkedTo records the matched wallets are linked to by the list, such as their holders
 */
@Schema(description = "Result of screening a crypto wallet address")
public record WalletScreeningResponseDto(
        String address,
        String normalizedAddress,
        String chain,
        boolean listed,
        int totalMatches,
        Instant screenedAt,
        List<EntityDto> matches,
        List<EntityDto> linkedTo) {}
