package dev.sieve.server.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Outbound DTO for a single match result.
 *
 * @param entity the matched sanctioned entity
 * @param score match confidence score (0.0–1.0)
 * @param matchedField which field produced the match
 * @param matchAlgorithm the algorithm that produced the match
 * @param nameScore the score of the name alone; present only when the request gave facts beyond the
 *     name
 * @param evidence how each fact beyond the name compared with the record; present only when the
 *     request gave such facts
 * @param resolvedId id of the resolved entity this record belongs to
 * @param otherListings the same party's records on other lists
 * @param decision the decision in force on this hit for the customer named in {@code
 *     X-Sieve-Reference}; absent when there is none
 */
@Schema(description = "A single match result from screening")
public record MatchResultDto(
        @Schema(description = "Matched sanctioned entity") EntityDto entity,
        @Schema(description = "Match confidence score (0.0-1.0)", example = "0.92") double score,
        @Schema(description = "Field that produced the match", example = "primaryName")
                String matchedField,
        @Schema(description = "Algorithm that produced the match", example = "JARO_WINKLER")
                String matchAlgorithm,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Score of the name alone, before date of birth, country and other"
                                        + " facts were weighed; only when such facts were given",
                        example = "0.88",
                        nullable = true)
                Double nameScore,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "How each fact beyond the name compared with the record; only"
                                        + " when such facts were given",
                        nullable = true)
                List<FieldMatchDto> evidence,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Id of the resolved entity this record belongs to: one party"
                                        + " listed by several regimes has one id",
                        example = "entity-ofac-sdn-36735",
                        nullable = true)
                String resolvedId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
                @Schema(
                        description =
                                "The same party's records on other lists; results are"
                                        + " collapsed to the best-scoring record per entity",
                        nullable = true)
                List<ListingDto> otherListings,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "The decision in force on this hit for the customer named in"
                                        + " X-Sieve-Reference; absent when there is none",
                        nullable = true)
                HitDecisionDto decision) {

    /**
     * Creates a result without a decision.
     *
     * @param entity the matched record
     * @param score the score
     * @param matchedField the field that matched
     * @param matchAlgorithm the algorithm
     * @param nameScore the name's own score, or {@code null}
     * @param evidence the evidence, or {@code null}
     * @param resolvedId the resolved entity's id, or {@code null}
     * @param otherListings the party's other records
     */
    public MatchResultDto(
            EntityDto entity,
            double score,
            String matchedField,
            String matchAlgorithm,
            Double nameScore,
            List<FieldMatchDto> evidence,
            String resolvedId,
            List<ListingDto> otherListings) {
        this(
                entity,
                score,
                matchedField,
                matchAlgorithm,
                nameScore,
                evidence,
                resolvedId,
                otherListings,
                null);
    }

    /**
     * Returns this result with the decision in force on it.
     *
     * @param decision the decision
     * @return the result
     */
    public MatchResultDto withDecision(HitDecisionDto decision) {
        return new MatchResultDto(
                entity,
                score,
                matchedField,
                matchAlgorithm,
                nameScore,
                evidence,
                resolvedId,
                otherListings,
                decision);
    }
}
