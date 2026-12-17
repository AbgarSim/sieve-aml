package dev.sieve.server.controller;

import com.fasterxml.jackson.databind.JsonNode;
import dev.sieve.store.onboarding.OnboardingApi;
import dev.sieve.store.onboarding.OnboardingRequestDto;
import dev.sieve.store.onboarding.OnboardingResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Onboarding scans: one call screens a customer, the people and companies behind it and its
 * wallets, and keeps the result as a case record.
 */
@RestController
@RequestMapping("/api/v1/onboarding")
@Tag(name = "Onboarding", description = "Screen a whole customer at onboarding")
public class OnboardingController {

    private final OnboardingApi onboarding;

    /**
     * Creates the controller.
     *
     * @param onboarding the shared scan
     */
    public OnboardingController(OnboardingApi onboarding) {
        this.onboarding = onboarding;
    }

    /**
     * Screens a customer profile.
     *
     * @param request the profile
     * @param actor who asks, stored in the audit trail
     * @param reference the caller's customer or case id, stored in the audit trail
     * @return the verdict, reasons, each party's hits and the case id
     */
    @PostMapping("/screen")
    @Operation(
            summary = "Screen a customer at onboarding",
            description =
                    "Screens the customer and every related party by name with date of birth,"
                            + " country, identifiers and address weighed in, and every wallet by"
                            + " exact address. Returns clear, review or match with the reasons,"
                            + " and stores the scan as a case record when a case file is set.")
    @ApiResponse(responseCode = "200", description = "Scan completed")
    @ApiResponse(responseCode = "400", description = "Invalid request, such as an unreadable date")
    public ResponseEntity<OnboardingResponseDto> screen(
            @Valid @RequestBody OnboardingRequestDto request,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false) String actor,
            @RequestHeader(value = ScreeningController.REFERENCE_HEADER, required = false)
                    String reference) {
        OnboardingResponseDto response = onboarding.screen(request, actor, reference);
        return ResponseEntity.ok(response);
    }

    /**
     * Returns a stored case.
     *
     * @param caseId the case id
     * @return the case record: request, result and when it ran
     */
    @GetMapping("/cases/{caseId}")
    @Operation(summary = "Get a stored onboarding case")
    @ApiResponse(responseCode = "200", description = "The case record")
    @ApiResponse(responseCode = "404", description = "No such case, or cases are not kept")
    public ResponseEntity<String> getCase(@PathVariable String caseId) {
        // The case is stored JSON; it is returned as written rather than re-serialised.
        return onboarding
                .findCase(caseId)
                .map(JsonNode::toString)
                .map(json -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
