package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;

/**
 * A reviewer's merge or split decision.
 *
 * @param id the decision id; ignored on input
 * @param kind {@code MERGE} or {@code SPLIT}
 * @param entityId one record id
 * @param otherEntityId the other record id
 * @param decidedAt when it was taken; ignored on input
 * @param decidedBy who took it; on input, the {@code X-Sieve-Actor} header is used when this is
 *     empty
 * @param note why
 */
@Schema(description = "A reviewer's decision that two records are, or are not, the same party")
public record ResolutionDecisionDto(
        @Schema(description = "Decision id", accessMode = Schema.AccessMode.READ_ONLY) String id,
        @NotBlank
                @Schema(
                        description =
                                "MERGE to treat the records as one entity, SPLIT to keep them"
                                        + " apart whatever automatic matching finds",
                        example = "SPLIT")
                String kind,
        @NotBlank @Schema(description = "One record id", example = "ofac-sdn-12345")
                String entityId,
        @NotBlank @Schema(description = "The other record id", example = "eu-6789")
                String otherEntityId,
        @Schema(accessMode = Schema.AccessMode.READ_ONLY) Instant decidedAt,
        @Schema(description = "Who decided", example = "analyst-7") String decidedBy,
        @Schema(description = "Why", example = "Different dates of birth on the source documents")
                String note) {}
