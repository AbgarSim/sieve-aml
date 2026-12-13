package dev.sieve.server.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * One resolved party and every list record grouped into it.
 *
 * @param resolvedId the entity id
 * @param records the records, earliest list first
 * @param decisions the reviewers' decisions that name any of these records
 */
@Schema(description = "A resolved entity: one party and its records on every list")
public record ResolvedEntityDto(
        @Schema(example = "entity-ofac-sdn-36735") String resolvedId,
        List<EntityDto> records,
        List<ResolutionDecisionDto> decisions) {}
