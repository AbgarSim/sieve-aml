package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.Set;

/**
 * Inbound DTO for screening a crypto wallet address on its own.
 *
 * @param address the wallet address
 * @param sources optional set of list sources to screen against
 */
@Schema(description = "Request to screen a crypto wallet address against sanctions lists")
public record WalletScreeningRequestDto(
        @NotBlank(message = "Address must not be blank")
                @Schema(
                        description = "Wallet address, as written on any chain",
                        example = "0x8576acc5c05d6ce88f4e49bf65bdf0c62f91353c")
                String address,
        @Schema(
                        description = "List sources to screen against",
                        example = "[\"OFAC_SDN\"]",
                        nullable = true)
                Set<String> sources) {}
