package dev.sieve.server.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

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
 * @param auditId id of the audit record storing this screening, or {@code null}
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
        List<EntityDto> linkedTo,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Id of the audit record that stores this screening; absent when"
                                        + " it could not be stored",
                        nullable = true)
                UUID auditId) {

    /**
     * Returns this response with the id of its audit record.
     *
     * @param id the audit record id
     * @return the response
     */
    public WalletScreeningResponseDto withAuditId(UUID id) {
        return new WalletScreeningResponseDto(
                address,
                normalizedAddress,
                chain,
                listed,
                totalMatches,
                screenedAt,
                matches,
                linkedTo,
                id);
    }
}
