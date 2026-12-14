package dev.sieve.server.controller;

import dev.sieve.server.decision.AlertDecision;
import dev.sieve.server.decision.AlertDecisionStore;
import dev.sieve.server.decision.AlertDecisions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Alert handling (roadmap 4.4): confirm or clear a hit, and approve or reject a decision as a
 * second reviewer. Behind the same bearer token as the audit trail.
 */
@RestController
@RequestMapping("/api/v1/decisions")
@Tag(name = "Decisions", description = "Confirm or clear hits, with an optional second reviewer")
public class DecisionController {

    private static final int MAX_LIMIT = 500;

    private final AlertDecisions decisions;
    private final AlertDecisionStore store;

    /**
     * Creates the controller.
     *
     * @param decisions takes and reviews decisions
     * @param store lists them
     */
    public DecisionController(AlertDecisions decisions, AlertDecisionStore store) {
        this.decisions = decisions;
        this.store = store;
    }

    /**
     * A decision on one hit of a stored screening.
     *
     * @param auditId the screening's audit record id, as its response returned it
     * @param list the hit record's list
     * @param entityId the hit record's id
     * @param decision {@code CONFIRMED} or {@code CLEARED}
     * @param note why
     */
    @Schema(description = "A decision on one hit of a stored screening")
    public record DecisionRequest(
            @NotNull UUID auditId,
            @NotBlank @Schema(example = "OFAC_SDN") String list,
            @NotBlank @Schema(example = "36735") String entityId,
            @NotBlank @Schema(example = "CLEARED") String decision,
            @NotBlank @Schema(example = "Date of birth 1990 does not match the listed 1965")
                    String note) {}

    /**
     * A second reviewer's answer.
     *
     * @param approved whether the decision is approved
     * @param note why, may be {@code null}
     */
    @Schema(description = "A second reviewer's answer")
    public record ReviewRequest(@NotNull Boolean approved, String note) {}

    /**
     * One page of decisions.
     *
     * @param decisions newest first
     * @param next pass as {@code before} for the next page; {@code null} on the last page
     */
    public record DecisionPage(List<AlertDecision> decisions, Instant next) {}

    /**
     * Confirms a hit as the customer or clears it as a false positive.
     *
     * @param request the decision
     * @param actor who decides; required
     * @return 201 with the stored decision
     */
    @PostMapping
    @Operation(
            summary = "Confirm or clear a hit",
            description =
                    "Takes a decision on one hit of a screening stored in the audit trail. The"
                            + " screening must carry a customer reference; the decision then"
                            + " applies to that customer's later screenings and monitoring.")
    public ResponseEntity<AlertDecision> decide(
            @Valid @RequestBody DecisionRequest request,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false)
                    String actor) {
        AlertDecision d =
                decisions.decide(
                        request.auditId(),
                        request.list().strip(),
                        request.entityId().strip(),
                        request.decision(),
                        request.note(),
                        actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(d);
    }

    /**
     * Shows one decision.
     *
     * @param id the decision's id
     * @return the decision, or 404
     */
    @GetMapping("/{id}")
    @Operation(summary = "Show a decision and its review")
    public ResponseEntity<AlertDecision> get(@PathVariable UUID id) {
        return store.find(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Lists decisions, newest first.
     *
     * @param reference only this customer's
     * @param pending only decisions waiting for a second reviewer
     * @param before only decisions taken before this time
     * @param limit page size, at most 500
     * @return one page
     */
    @GetMapping
    @Operation(summary = "List decisions, or those waiting for a second reviewer")
    public DecisionPage list(
            @RequestParam(required = false) String reference,
            @RequestParam(defaultValue = "false") boolean pending,
            @RequestParam(required = false) Instant before,
            @RequestParam(defaultValue = "100") int limit) {
        int n = Math.max(1, Math.min(MAX_LIMIT, limit));
        List<AlertDecision> page = store.list(reference, pending, before, n);
        return new DecisionPage(
                page, page.size() < n ? null : page.get(page.size() - 1).decidedAt());
    }

    /**
     * Approves or rejects a decision as the second reviewer.
     *
     * @param id the decision's id
     * @param request the answer
     * @param actor who reviews; required, and not the person who decided
     * @return the decision with its review
     */
    @PostMapping("/{id}/review")
    @Operation(summary = "Approve or reject a decision as the second reviewer")
    public AlertDecision review(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewRequest request,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false)
                    String actor) {
        return decisions.review(id, request.approved(), request.note(), actor);
    }
}
