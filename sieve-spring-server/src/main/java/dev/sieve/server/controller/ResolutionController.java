package dev.sieve.server.controller;

import dev.sieve.core.dedup.CanonicalEntity;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.resolution.ResolutionDecision;
import dev.sieve.match.resolution.EntityResolutionService;
import dev.sieve.server.dto.ResolutionDecisionDto;
import dev.sieve.server.dto.ResolvedEntityDto;
import dev.sieve.server.mapper.ScreeningMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entity resolution (roadmap 2.7): which records are one party, and reviewers' merge and split
 * decisions, which are kept by record id and survive every refresh.
 */
@RestController
@RequestMapping("/api/v1/resolution")
@Tag(name = "Entity resolution", description = "One party across lists; merge and split decisions")
public class ResolutionController {

    private final EntityResolutionService service;
    private final EntityIndex entityIndex;
    private final ScreeningMapper mapper;

    /**
     * Creates the controller.
     *
     * @param service the resolution service
     * @param entityIndex the loaded records
     * @param mapper the DTO mapper
     */
    public ResolutionController(
            EntityResolutionService service, EntityIndex entityIndex, ScreeningMapper mapper) {
        this.service = service;
        this.entityIndex = entityIndex;
        this.mapper = mapper;
    }

    /**
     * The resolved entity a record belongs to.
     *
     * @param id a record id
     * @return the entity with all its records, or 404 when the record is unknown
     */
    @GetMapping("/entities/{id}")
    @Operation(
            summary = "Resolved entity of a record",
            description =
                    "Every list record grouped with this one as the same party, and the decisions"
                            + " that name them. Before the first resolution after startup, the"
                            + " record stands alone.")
    @ApiResponse(responseCode = "200", description = "The resolved entity")
    @ApiResponse(responseCode = "404", description = "No record with this id")
    public ResponseEntity<ResolvedEntityDto> entity(@PathVariable("id") String id) {
        SanctionedEntity record = entityIndex.findById(id).orElse(null);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }
        CanonicalEntity canonical = service.resolution().canonicalOf(id).orElse(null);
        List<SanctionedEntity> records =
                canonical == null
                        ? List.of(record)
                        : canonical.sourceEntities().values().stream()
                                .flatMap(List::stream)
                                .sorted(
                                        Comparator.comparing(SanctionedEntity::listSource)
                                                .thenComparing(SanctionedEntity::id))
                                .toList();
        Set<String> ids = records.stream().map(SanctionedEntity::id).collect(Collectors.toSet());
        List<ResolutionDecisionDto> decisions =
                service.decisions().stream()
                        .filter(d -> ids.contains(d.entityId()) || ids.contains(d.otherEntityId()))
                        .map(ResolutionController::toDto)
                        .toList();
        return ResponseEntity.ok(
                new ResolvedEntityDto(
                        canonical == null ? "entity-" + id : canonical.canonicalId(),
                        records.stream().map(mapper::toEntityDto).toList(),
                        decisions));
    }

    /**
     * Every recorded decision.
     *
     * @return the decisions, oldest first
     */
    @GetMapping("/decisions")
    @Operation(summary = "List merge and split decisions")
    public List<ResolutionDecisionDto> decisions() {
        return service.decisions().stream().map(ResolutionController::toDto).toList();
    }

    /**
     * Records a merge or split decision; resolution runs again in the background.
     *
     * @param dto the decision
     * @param actor who decides, used when the body names nobody
     * @return the stored decision
     */
    @PostMapping("/decisions")
    @Operation(
            summary = "Record a merge or split decision",
            description =
                    "MERGE treats two records as one party; SPLIT keeps them apart whatever"
                            + " automatic matching finds. Decisions are kept by record id, so they"
                            + " apply again after every refresh; a later decision about the same"
                            + " records wins. Resolution runs again within seconds.")
    @ApiResponse(responseCode = "201", description = "Decision stored")
    @ApiResponse(responseCode = "400", description = "Unknown kind or the same id twice")
    public ResponseEntity<ResolutionDecisionDto> decide(
            @Valid @RequestBody ResolutionDecisionDto dto,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false)
                    String actor) {
        ResolutionDecision.Kind kind =
                ResolutionDecision.Kind.valueOf(dto.kind().strip().toUpperCase(Locale.ROOT));
        String by = dto.decidedBy() == null || dto.decidedBy().isBlank() ? actor : dto.decidedBy();
        ResolutionDecision decision =
                service.decide(kind, dto.entityId(), dto.otherEntityId(), by, dto.note());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(decision));
    }

    /**
     * Withdraws a decision; automatic matching decides that pair again.
     *
     * @param id the decision id
     * @return 204, or 404 when there is no such decision
     */
    @DeleteMapping("/decisions/{id}")
    @Operation(summary = "Withdraw a merge or split decision")
    public ResponseEntity<Void> withdraw(@PathVariable("id") String id) {
        return service.withdraw(id).isPresent()
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    private static ResolutionDecisionDto toDto(ResolutionDecision d) {
        return new ResolutionDecisionDto(
                d.id(),
                d.kind().name(),
                d.entityId(),
                d.otherEntityId(),
                d.decidedAt(),
                d.decidedBy(),
                d.note());
    }
}
