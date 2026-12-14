package dev.sieve.server.controller;

import com.fasterxml.jackson.databind.JsonNode;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.IndexStats;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.match.onboarding.OnboardingHit;
import dev.sieve.match.onboarding.OnboardingParty;
import dev.sieve.match.onboarding.OnboardingProfile;
import dev.sieve.match.onboarding.OnboardingResult;
import dev.sieve.match.onboarding.OnboardingScreener;
import dev.sieve.match.onboarding.PartyResult;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.audit.ScreeningAuditRecorder.Caller;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.OnboardingRequestDto;
import dev.sieve.server.dto.OnboardingRequestDto.PartyDto;
import dev.sieve.server.dto.OnboardingResponseDto;
import dev.sieve.server.dto.OnboardingResponseDto.DatasetDto;
import dev.sieve.server.dto.OnboardingResponseDto.EvidenceDto;
import dev.sieve.server.dto.OnboardingResponseDto.HitDto;
import dev.sieve.server.dto.OnboardingResponseDto.PartyResultDto;
import dev.sieve.server.onboarding.OnboardingCaseStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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

    private final OnboardingScreener screener;
    private final EntityIndex entityIndex;
    private final SieveProperties properties;
    private final OnboardingCaseStore cases;
    private final ScreeningAuditRecorder auditRecorder;

    /**
     * Creates the controller.
     *
     * @param matchEngine the engine names are screened with
     * @param entityIndex the loaded records
     * @param properties configuration
     * @param cases where case records are kept
     * @param auditRecorder stores every scan in the audit trail
     */
    public OnboardingController(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            SieveProperties properties,
            OnboardingCaseStore cases,
            ScreeningAuditRecorder auditRecorder) {
        this.screener = new OnboardingScreener(matchEngine);
        this.entityIndex = entityIndex;
        this.properties = properties;
        this.cases = cases;
        this.auditRecorder = auditRecorder;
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
        long started = System.nanoTime();
        double threshold =
                request.threshold() != null
                        ? request.threshold()
                        : properties.screening().defaultThreshold();
        OnboardingProfile profile = profile(request);
        int maxHits = properties.onboarding() == null ? 10 : properties.onboarding().maxHits();
        OnboardingResult result = screener.screen(profile, entityIndex, threshold, maxHits);
        OnboardingResponseDto response = toDto(result, request);
        List<HitDto> hits = response.parties().stream().flatMap(p -> p.hits().stream()).toList();
        Optional<UUID> auditId =
                auditRecorder.recordResult(
                        "ONBOARDING",
                        new Caller(actor, reference),
                        request.customer().name(),
                        request,
                        threshold,
                        response.verdict().toUpperCase(Locale.ROOT),
                        hits.size(),
                        hits.stream()
                                .mapToDouble(HitDto::score)
                                .boxed()
                                .max(Double::compare)
                                .orElse(null),
                        response,
                        (System.nanoTime() - started) / 1_000_000);
        if (auditId.isPresent()) {
            response = response.withAuditId(auditId.get());
        }
        cases.save(request, response);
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
        return cases.find(caseId)
                .map(JsonNode::toString)
                .map(json -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Turns a request into the profile the screener reads; also used to re-run a stored scan.
     *
     * @param request the request as sent
     * @return the profile
     */
    public static OnboardingProfile profile(OnboardingRequestDto request) {
        return new OnboardingProfile(
                party(request.customer(), "customer"),
                request.relatedParties() == null
                        ? List.of()
                        : request.relatedParties().stream()
                                .map(p -> party(p, "representative"))
                                .toList(),
                request.wallets());
    }

    private static OnboardingParty party(PartyDto p, String defaultRole) {
        return new OnboardingParty(
                p.role() == null || p.role().isBlank()
                        ? defaultRole
                        : p.role().strip().toLowerCase(Locale.ROOT),
                "company".equalsIgnoreCase(p.type()),
                p.name(),
                p.aliases(),
                Optional.ofNullable(p.dateOfBirth()),
                Optional.ofNullable(p.country()),
                p.identifiers(),
                Optional.ofNullable(p.address()),
                Optional.ofNullable(p.gender()),
                Optional.ofNullable(p.ownership()));
    }

    private OnboardingResponseDto toDto(OnboardingResult r, OnboardingRequestDto request) {
        List<PartyDto> sent =
                request.relatedParties() == null ? List.of() : request.relatedParties();
        List<PartyResultDto> parties =
                r.parties().stream()
                        .map(
                                p ->
                                        new PartyResultDto(
                                                partyView(p, request.customer(), sent),
                                                p.hits().stream().map(this::hit).toList(),
                                                p.verdict().name().toLowerCase(Locale.ROOT),
                                                p.notes()))
                        .toList();
        IndexStats stats = entityIndex.stats();
        String date =
                stats.lastUpdated() == null
                        ? null
                        : stats.lastUpdated().atZone(ZoneOffset.UTC).toLocalDate().toString();
        return new OnboardingResponseDto(
                UUID.randomUUID().toString(),
                Instant.now(),
                r.verdict().name().toLowerCase(Locale.ROOT),
                r.reasons(),
                parties,
                List.of(),
                new DatasetDto(
                        "Sieve server", date, stats.countBySource().size(), stats.totalEntities()),
                r.threshold(),
                null);
    }

    /** The party as the request sent it, so the page shows what was screened. */
    private static Object partyView(PartyResult p, PartyDto customer, List<PartyDto> sent) {
        if (p.wallet().isPresent()) {
            return Map.of("role", "wallet", "name", p.wallet().get());
        }
        OnboardingParty party = p.party().orElseThrow();
        if (party.role().equals("customer") && party.name().equals(customer.name())) {
            return withRole(customer, "customer");
        }
        return sent.stream()
                .filter(s -> s.name().equals(party.name()))
                .findFirst()
                .map(s -> withRole(s, party.role()))
                .orElse(null);
    }

    private static PartyDto withRole(PartyDto p, String role) {
        return new PartyDto(
                role,
                p.type() == null ? "person" : p.type(),
                p.name(),
                p.aliases(),
                p.dateOfBirth(),
                p.country(),
                p.identifiers(),
                p.address(),
                p.gender(),
                p.ownership());
    }

    private HitDto hit(OnboardingHit h) {
        var e = h.entity();
        return new HitDto(
                e.listSource().name() + "/" + e.id(),
                e.primaryName().fullName(),
                e.listSource().name(),
                e.listSource().displayName(),
                e.topics().isEmpty()
                        ? List.of(RiskTopic.SANCTION.name())
                        : e.topics().stream().map(RiskTopic::name).sorted().toList(),
                e.entityType() == EntityType.CRYPTO_WALLET
                        ? "wallet"
                        : e.entityType().name().toLowerCase(Locale.ROOT),
                round(h.score()),
                h.evidence().isEmpty() && h.nameScore() == h.score() ? null : round(h.nameScore()),
                h.evidence().stream().map(OnboardingController::evidence).toList(),
                h.reason(),
                h.strong());
    }

    private static EvidenceDto evidence(FieldMatch f) {
        return new EvidenceDto(f.field(), f.outcome().name(), f.recordValue());
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
