package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.Set;

/**
 * Inbound DTO for screening by identifier alone.
 *
 * @param identifiers identifier values as written, such as a passport number, IMO number, LEI or
 *     SWIFT/BIC code
 * @param type optional identifier type to restrict the match to, such as {@code PASSPORT} or {@code
 *     IMO_NUMBER}
 * @param sources optional list sources to screen against
 * @param topics optional risk topics to keep
 */
@Schema(description = "Request to screen identifiers alone, with no name")
public record IdentifierScreeningRequestDto(
        @NotEmpty(message = "identifiers must not be empty")
                @Schema(
                        description =
                                "Identifier values as written; case, spaces and punctuation are"
                                        + " ignored. Values shorter than 5 letters and digits are"
                                        + " skipped",
                        example = "[\"9187629\"]")
                List<String> identifiers,
        @Schema(
                        description =
                                "Identifier type: PASSPORT, NATIONAL_ID, TAX_ID, IMO_NUMBER, MMSI,"
                                        + " REGISTRATION_NUMBER, SWIFT_BIC, LEI, ISIN,"
                                        + " CRYPTO_ADDRESS, BUSINESS_REGISTRATION or OTHER",
                        example = "IMO_NUMBER",
                        nullable = true)
                String type,
        @Schema(
                        description = "List sources to screen against",
                        example = "[\"OFAC_SDN\"]",
                        nullable = true)
                Set<String> sources,
        @Schema(
                        description = "Risk topics to keep, as in /screen",
                        example = "[\"SANCTION\"]",
                        nullable = true)
                Set<String> topics) {}
