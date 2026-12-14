package dev.sieve.server.controller;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.match.IdentifierLookup;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.audit.ScreeningAuditRecorder.Caller;
import dev.sieve.server.audit.ScreeningAuditRecorder.Screening;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.decision.AlertDecisions;
import dev.sieve.server.dto.IdentifierScreeningRequestDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import dev.sieve.server.mapper.ScreeningMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Screens identifiers alone: an exact match counts as a strong match with no name given. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Screening", description = "Sanctions list screening operations")
public class IdentifierScreeningController {

    /** The score given to an exact identifier match. */
    static final double SCORE = 1.0;

    private final EntityIndex entityIndex;
    private final ScreeningMapper mapper;
    private final SieveProperties properties;
    private final ScreeningAuditRecorder auditRecorder;
    private final ObjectProvider<AlertDecisions> decisions;
    private final IdentifierLookup lookup = new IdentifierLookup();

    /**
     * Creates the controller.
     *
     * @param entityIndex the entity index to screen against
     * @param mapper the DTO mapper
     * @param properties the Sieve configuration properties
     * @param auditRecorder stores every screening in the audit trail
     * @param decisions marks hits with the decisions in force for the customer
     */
    public IdentifierScreeningController(
            EntityIndex entityIndex,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder auditRecorder,
            ObjectProvider<AlertDecisions> decisions) {
        this.entityIndex = entityIndex;
        this.mapper = mapper;
        this.properties = properties;
        this.auditRecorder = auditRecorder;
        this.decisions = decisions;
    }

    /**
     * Screens identifier values against the identifiers on the loaded lists.
     *
     * @param requestDto the request
     * @param actor who asks, stored in the audit trail
     * @param reference the caller's customer or case id, stored in the audit trail
     * @return the records holding any of the identifiers, each with score 1.0
     */
    @PostMapping("/screen/identifier")
    @Operation(
            summary = "Screen identifiers alone",
            description =
                    "Exact match of passport, national id, tax id, IMO, MMSI, LEI, SWIFT/BIC,"
                            + " ISIN, registration numbers and wallet addresses against the"
                            + " identifiers on the loaded lists, after removing case, spaces and"
                            + " punctuation. An exact match is a strong match on its own and"
                            + " scores 1.0; no name is needed.")
    @ApiResponse(responseCode = "200", description = "Identifier screening completed")
    @ApiResponse(responseCode = "400", description = "Invalid request parameters")
    public ResponseEntity<ScreeningResponseDto> screen(
            @Valid @RequestBody IdentifierScreeningRequestDto requestDto,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false) String actor,
            @RequestHeader(value = ScreeningController.REFERENCE_HEADER, required = false)
                    String reference) {
        long started = System.nanoTime();
        Optional<IdentifierType> type =
                requestDto.type() == null || requestDto.type().isBlank()
                        ? Optional.empty()
                        : Optional.of(IdentifierType.fromString(requestDto.type()));
        Optional<Set<ListSource>> sources =
                requestDto.sources() == null || requestDto.sources().isEmpty()
                        ? Optional.empty()
                        : Optional.of(
                                requestDto.sources().stream()
                                        .map(ListSource::fromString)
                                        .collect(Collectors.toSet()));
        List<MatchResult> results =
                lookup.find(
                        requestDto.identifiers(),
                        type,
                        sources,
                        ScreeningMapper.topics(requestDto.topics()),
                        SCORE,
                        entityIndex);
        long durationMs = (System.nanoTime() - started) / 1_000_000;

        String query = String.join(", ", requestDto.identifiers());
        ScreeningResponseDto response =
                mapper.toScreeningResponse(query, results, properties.screening().maxResults());
        Optional<UUID> auditId =
                auditRecorder.record(
                        "IDENTIFIER",
                        new Caller(actor, reference),
                        new Screening(query, requestDto, SCORE, results, durationMs));
        if (auditId.isPresent()) {
            response = response.withAuditId(auditId.get());
        }
        AlertDecisions d = decisions.getIfAvailable();
        if (d != null) {
            response = d.mark(reference, results, response);
        }
        return ResponseEntity.ok(response);
    }
}
