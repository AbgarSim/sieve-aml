package dev.sieve.store.onboarding;

import com.fasterxml.jackson.databind.JsonNode;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.IndexStats;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.ingest.ukpsc.CompaniesHouseOwnerLookup;
import dev.sieve.ingest.ukpsc.RegisteredOwner;
import dev.sieve.match.onboarding.OnboardingHit;
import dev.sieve.match.onboarding.OnboardingParty;
import dev.sieve.match.onboarding.OnboardingProfile;
import dev.sieve.match.onboarding.OnboardingResult;
import dev.sieve.match.onboarding.OnboardingScreener;
import dev.sieve.match.onboarding.PartyResult;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.onboarding.OnboardingRequestDto.PartyDto;
import dev.sieve.store.onboarding.OnboardingResponseDto.DatasetDto;
import dev.sieve.store.onboarding.OnboardingResponseDto.EvidenceDto;
import dev.sieve.store.onboarding.OnboardingResponseDto.HitDto;
import dev.sieve.store.onboarding.OnboardingResponseDto.PartyResultDto;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The customer onboarding scan (one call screens a customer, its related parties and wallets, and
 * gives a verdict), shared by both servers: the scan, its audit record and the case file.
 */
public class OnboardingApi {

    private final OnboardingScreener screener;
    private final EntityIndex entityIndex;
    private final double defaultThreshold;
    private final int maxHits;
    private final OnboardingCaseStore cases;
    private final AuditRecorder auditRecorder;
    private final OwnerSource owners;

    /**
     * Where a UK company's registered owners come from.
     *
     * @see CompaniesHouseOwnerLookup
     */
    @FunctionalInterface
    public interface OwnerSource {
        /**
         * The company's current owners.
         *
         * @param companyNumber the company number, normalized
         * @return the owners
         * @throws Exception if the lookup fails
         */
        List<RegisteredOwner> owners(String companyNumber) throws Exception;
    }

    /**
     * Creates the scan.
     *
     * @param matchEngine scores names
     * @param entityIndex the loaded records
     * @param defaultThreshold the threshold when a request names none
     * @param maxHits the most hits shown per party
     * @param cases the case file
     * @param auditRecorder stores each scan in the audit trail, or {@code null} for none
     */
    public OnboardingApi(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            double defaultThreshold,
            int maxHits,
            OnboardingCaseStore cases,
            AuditRecorder auditRecorder) {
        this(matchEngine, entityIndex, defaultThreshold, maxHits, cases, auditRecorder, null);
    }

    /**
     * Creates the scan, with a source of UK companies' registered owners.
     *
     * @param matchEngine scores names
     * @param entityIndex the loaded records
     * @param defaultThreshold the threshold when a request names none
     * @param maxHits the most hits shown per party
     * @param cases the case file
     * @param auditRecorder stores each scan in the audit trail, or {@code null} for none
     * @param owners looks up a UK company's owners, or {@code null} when none is configured
     */
    public OnboardingApi(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            double defaultThreshold,
            int maxHits,
            OnboardingCaseStore cases,
            AuditRecorder auditRecorder,
            OwnerSource owners) {
        this.owners = owners;
        this.screener = new OnboardingScreener(matchEngine);
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex must not be null");
        this.defaultThreshold = defaultThreshold;
        this.maxHits = maxHits;
        this.cases = Objects.requireNonNull(cases, "cases must not be null");
        this.auditRecorder = auditRecorder;
    }

    /**
     * Screens a customer with its related parties and wallets, stores the scan in the audit trail
     * and the case file, and answers with the verdict.
     *
     * @param request the scan, already checked
     * @param actor who asks, may be {@code null}
     * @param reference the customer reference, may be {@code null}
     * @return the result
     */
    public OnboardingResponseDto screen(
            OnboardingRequestDto request, String actor, String reference) {
        long started = System.nanoTime();
        List<String> lookupNotes = new ArrayList<>();
        Set<String> found = new HashSet<>();
        request = withRegisteredOwners(request, lookupNotes, found);
        double threshold = request.threshold() != null ? request.threshold() : defaultThreshold;
        OnboardingResult result =
                screener.screen(profile(request), entityIndex, threshold, maxHits);
        OnboardingResponseDto response = noted(toDto(result, request), lookupNotes, found);
        if (auditRecorder != null) {
            List<HitDto> hits =
                    response.parties().stream().flatMap(p -> p.hits().stream()).toList();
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
        }
        cases.save(request, response);
        return response;
    }

    /**
     * The request with the owners the UK register names for the customer's company added as related
     * parties, unless the request already names them. A failed lookup leaves the request as it is
     * and says why in {@code notes}.
     */
    private OnboardingRequestDto withRegisteredOwners(
            OnboardingRequestDto request, List<String> notes, Set<String> found) {
        if (request.ukCompanyNumber() == null || request.ukCompanyNumber().isBlank()) {
            return request;
        }
        Optional<String> number = CompaniesHouseOwnerLookup.normalize(request.ukCompanyNumber());
        if (number.isEmpty()) {
            notes.add(
                    "Owners not looked up: \""
                            + request.ukCompanyNumber()
                            + "\" is not a UK company number");
            return request;
        }
        if (owners == null) {
            notes.add("Owners not looked up: this server has no Companies House API key");
            return request;
        }
        List<RegisteredOwner> registered;
        try {
            registered = owners.owners(number.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            notes.add("Owners not looked up: interrupted");
            return request;
        } catch (Exception e) {
            notes.add("Owners not looked up in the UK register: " + e.getMessage());
            return request;
        }
        List<PartyDto> parties =
                new ArrayList<>(
                        request.relatedParties() == null ? List.of() : request.relatedParties());
        Set<String> named = new HashSet<>();
        parties.forEach(p -> named.add(key(p.name())));
        int added = 0;
        int withheld = 0;
        for (RegisteredOwner owner : registered) {
            if (owner.name() == null) {
                withheld++;
                continue;
            }
            if (named.contains(key(owner.name())) || parties.size() >= 50) {
                continue;
            }
            boolean company = !owner.kind().equals("person");
            parties.add(
                    new PartyDto(
                            "owner",
                            company ? "company" : "person",
                            owner.name(),
                            null,
                            owner.birthMonth(),
                            company ? owner.country() : owner.nationality(),
                            owner.registrationNumber() == null
                                    ? null
                                    : List.of(owner.registrationNumber()),
                            null,
                            null,
                            owner.share()));
            named.add(key(owner.name()));
            found.add(owner.name());
            added++;
        }
        notes.add(
                "UK company register: "
                        + registered.size()
                        + " current owner"
                        + (registered.size() == 1 ? "" : "s")
                        + " for company "
                        + number.get()
                        + ", "
                        + added
                        + " not declared and added"
                        + (withheld > 0 ? ", " + withheld + " withheld by Companies House" : ""));
        return new OnboardingRequestDto(
                request.customer(),
                parties,
                request.wallets(),
                request.threshold(),
                request.ukCompanyNumber());
    }

    private static String key(String name) {
        return name == null ? "" : name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /** The response with the lookup's notes in its reasons and on each owner it added. */
    private static OnboardingResponseDto noted(
            OnboardingResponseDto response, List<String> notes, Set<String> found) {
        if (notes.isEmpty()) {
            return response;
        }
        List<String> reasons = new ArrayList<>(response.reasons());
        reasons.addAll(notes);
        List<PartyResultDto> parties = new ArrayList<>();
        for (PartyResultDto party : response.parties()) {
            if (party.party() instanceof PartyDto p && found.contains(p.name())) {
                List<String> partyNotes = new ArrayList<>(party.notes());
                partyNotes.add("Found in the UK company register, not declared by the customer");
                parties.add(
                        new PartyResultDto(
                                party.party(), party.hits(), party.verdict(), partyNotes));
            } else {
                parties.add(party);
            }
        }
        return new OnboardingResponseDto(
                response.caseId(),
                response.createdAt(),
                response.verdict(),
                reasons,
                parties,
                response.faceHints(),
                response.dataset(),
                response.threshold(),
                response.auditId());
    }

    /**
     * A stored case, as written.
     *
     * @param caseId the case id
     * @return the stored record, empty when there is none
     */
    public Optional<JsonNode> findCase(String caseId) {
        return cases.find(caseId);
    }

    /**
     * What is wrong with a request, for a server that does not run Bean Validation: the checks the
     * request record's annotations declare.
     *
     * @param request the request
     * @return the problem, or empty when the request is fine
     */
    public static Optional<String> problem(OnboardingRequestDto request) {
        if (request == null || request.customer() == null) {
            return Optional.of("customer is required");
        }
        if (blank(request.customer().name())) {
            return Optional.of("customer.name is required");
        }
        if (request.relatedParties() != null) {
            if (request.relatedParties().size() > 50) {
                return Optional.of("relatedParties holds at most 50 parties");
            }
            for (PartyDto p : request.relatedParties()) {
                if (p == null || blank(p.name())) {
                    return Optional.of("every related party needs a name");
                }
            }
        }
        if (request.wallets() != null && request.wallets().size() > 50) {
            return Optional.of("wallets holds at most 50 addresses");
        }
        if (request.threshold() != null
                && (request.threshold() < 0.0 || request.threshold() > 1.0)) {
            return Optional.of("threshold must be between 0.0 and 1.0");
        }
        if (request.ukCompanyNumber() != null && request.ukCompanyNumber().length() > 12) {
            return Optional.of("ukCompanyNumber holds at most 12 characters");
        }
        return Optional.empty();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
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
                h.evidence().stream().map(OnboardingApi::evidence).toList(),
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
