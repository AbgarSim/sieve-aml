package dev.sieve.server.controller;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.audit.ScreeningAuditRecorder.Caller;
import dev.sieve.server.audit.ScreeningAuditRecorder.Screening;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.decision.AlertDecisions;
import dev.sieve.server.dto.BatchScreeningRequestDto;
import dev.sieve.server.dto.BatchScreeningResponseDto;
import dev.sieve.server.dto.ScreeningRequestDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import dev.sieve.server.mapper.ScreeningMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for sanctions name screening. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Screening", description = "Name screening against sanctions lists")
public class ScreeningController {

    private static final Logger log = LoggerFactory.getLogger(ScreeningController.class);

    /** Request header naming the user or system that asks; stored in the audit trail. */
    public static final String ACTOR_HEADER = "X-Sieve-Actor";

    /** Request header with the caller's customer or case id; stored in the audit trail. */
    public static final String REFERENCE_HEADER = "X-Sieve-Reference";

    private final MatchEngine matchEngine;
    private final EntityIndex entityIndex;
    private final ScreeningMapper mapper;
    private final SieveProperties properties;
    private final ScreeningAuditRecorder auditRecorder;
    private final ObjectProvider<AlertDecisions> decisions;

    /**
     * Creates a new screening controller.
     *
     * @param matchEngine the match engine to use for screening
     * @param entityIndex the entity index to screen against
     * @param mapper the DTO mapper
     * @param properties the Sieve configuration properties
     * @param auditRecorder stores every screening in the audit trail
     * @param decisions marks hits with the decisions in force for the customer
     */
    public ScreeningController(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            ScreeningMapper mapper,
            SieveProperties properties,
            ScreeningAuditRecorder auditRecorder,
            ObjectProvider<AlertDecisions> decisions) {
        this.matchEngine = matchEngine;
        this.entityIndex = entityIndex;
        this.mapper = mapper;
        this.properties = properties;
        this.auditRecorder = auditRecorder;
        this.decisions = decisions;
    }

    /**
     * Screens a name against the loaded sanctions lists.
     *
     * @param requestDto the screening request
     * @param actor who asks, stored in the audit trail
     * @param reference the caller's customer or case id, stored in the audit trail
     * @return the screening response with match results
     */
    @PostMapping("/screen")
    @Operation(
            summary = "Screen a name against sanctions lists",
            description =
                    "Screens the given name against all loaded sanctions lists using configured"
                            + " match engines. Returns matching entities sorted by score.")
    @ApiResponse(responseCode = "200", description = "Screening completed successfully")
    @ApiResponse(responseCode = "400", description = "Invalid request parameters")
    public ResponseEntity<ScreeningResponseDto> screen(
            @Valid @RequestBody ScreeningRequestDto requestDto,
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @RequestHeader(value = REFERENCE_HEADER, required = false) String reference) {
        log.debug(
                "Screening request [name={}, threshold={}]",
                requestDto.name(),
                requestDto.threshold());

        long started = System.nanoTime();
        ScreeningRequest domainRequest =
                mapper.toDomain(requestDto, properties.screening().defaultThreshold());
        List<MatchResult> results = returned(matchEngine.screen(domainRequest, entityIndex));
        long durationMs = (System.nanoTime() - started) / 1_000_000;

        ScreeningResponseDto response =
                mapper.toScreeningResponse(
                        requestDto.name(), results, properties.screening().maxResults());
        Optional<UUID> auditId =
                auditRecorder.record(
                        "NAME",
                        new Caller(actor, reference),
                        new Screening(
                                requestDto.name(),
                                requestDto,
                                domainRequest.threshold(),
                                results,
                                durationMs));
        if (auditId.isPresent()) {
            response = response.withAuditId(auditId.get());
        }
        response = marked(reference, results, response);

        log.debug(
                "Screening complete [name={}, matches={}]",
                requestDto.name(),
                response.totalMatches());

        return ResponseEntity.ok(response);
    }

    /**
     * Screens multiple names against the loaded sanctions lists in a single request.
     *
     * @param batchDto the batch screening request containing multiple names
     * @param actor who asks, stored in the audit trail
     * @param reference the caller's customer or case id, stored in the audit trail
     * @return the batch screening response with results for each name
     */
    @PostMapping("/screen/batch")
    @Operation(
            summary = "Batch screen names against sanctions lists",
            description =
                    "Screens multiple names against all loaded sanctions lists in a single request."
                            + " Returns individual results for each name.")
    @ApiResponse(responseCode = "200", description = "Batch screening completed successfully")
    @ApiResponse(responseCode = "400", description = "Invalid request parameters")
    public ResponseEntity<BatchScreeningResponseDto> screenBatch(
            @Valid @RequestBody BatchScreeningRequestDto batchDto,
            @RequestHeader(value = ACTOR_HEADER, required = false) String actor,
            @RequestHeader(value = REFERENCE_HEADER, required = false) String reference) {
        log.debug("Batch screening request [size={}]", batchDto.requests().size());

        List<ScreeningResponseDto> responses = new ArrayList<>(batchDto.requests().size());
        List<Screening> screenings = new ArrayList<>(batchDto.requests().size());
        for (ScreeningRequestDto requestDto : batchDto.requests()) {
            long started = System.nanoTime();
            ScreeningRequest domainRequest =
                    mapper.toDomain(requestDto, properties.screening().defaultThreshold());
            List<MatchResult> results = returned(matchEngine.screen(domainRequest, entityIndex));
            long durationMs = (System.nanoTime() - started) / 1_000_000;
            responses.add(
                    mapper.toScreeningResponse(
                            requestDto.name(), results, properties.screening().maxResults()));
            screenings.add(
                    new Screening(
                            requestDto.name(),
                            requestDto,
                            domainRequest.threshold(),
                            results,
                            durationMs));
        }
        List<UUID> auditIds =
                auditRecorder.recordAll(
                        "BATCH_NAME", UUID.randomUUID(), new Caller(actor, reference), screenings);
        if (auditIds.size() == responses.size()) {
            for (int i = 0; i < responses.size(); i++) {
                responses.set(i, responses.get(i).withAuditId(auditIds.get(i)));
            }
        }
        for (int i = 0; i < responses.size(); i++) {
            responses.set(i, marked(reference, screenings.get(i).results(), responses.get(i)));
        }

        BatchScreeningResponseDto response =
                new BatchScreeningResponseDto(batchDto.requests().size(), Instant.now(), responses);

        log.debug(
                "Batch screening complete [requests={}, totalMatches={}]",
                response.totalRequests(),
                responses.stream().mapToInt(ScreeningResponseDto::totalMatches).sum());

        return ResponseEntity.ok(response);
    }

    /** Marks hits with the decisions in force for the customer, when there is a reference. */
    private ScreeningResponseDto marked(
            String reference, List<MatchResult> results, ScreeningResponseDto response) {
        AlertDecisions d = decisions == null ? null : decisions.getIfAvailable();
        return d == null ? response : d.mark(reference, results, response);
    }

    /** The results the response returns, so the audit trail stores exactly what the caller saw. */
    private List<MatchResult> returned(List<MatchResult> results) {
        int max = properties.screening().maxResults();
        return results.size() > max ? List.copyOf(results.subList(0, max)) : results;
    }
}
