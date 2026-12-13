package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Another list's record of the same party.
 *
 * @param id the record id
 * @param listSource the list
 * @param primaryName the name as that list writes it
 */
@Schema(description = "Another list's record of the same resolved entity")
public record ListingDto(
        @Schema(example = "eu-13") String id,
        @Schema(example = "EU_CONSOLIDATED") String listSource,
        @Schema(example = "Vladimir Vladimirovich PUTIN") String primaryName) {}
