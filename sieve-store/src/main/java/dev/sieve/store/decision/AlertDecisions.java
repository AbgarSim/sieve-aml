package dev.sieve.store.decision;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.ingest.dataset.EntityDigest;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditRecorder.Caller;
import dev.sieve.store.audit.AuditTrail;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Alert handling (roadmap 4.4): analysts confirm a hit as the customer or clear it as a false
 * positive, optionally subject to a second reviewer. A clearance in force works as an allow list
 * entry: the same customer's later screenings mark the hit as cleared and leave it out of {@code
 * openMatches}, and monitoring does not send it to the webhook, until the list changes the record.
 *
 * <p>Framework-free so both servers use it; refused requests throw {@link StoreRequestException}
 * with the HTTP status to answer.
 */
public class AlertDecisions {

    private static final Logger log = LoggerFactory.getLogger(AlertDecisions.class);
    private static final Set<String> DECIDABLE =
            Set.of("NAME", "BATCH_NAME", "IDENTIFIER", "MONITORING");
    private static final TypeReference<List<Map<String, Object>>> HITS = new TypeReference<>() {};

    private final AlertDecisionStore store;
    private final AuditTrail trail;
    private final AuditRecorder recorder;
    private final EntityIndex index;
    private final String secondReview;
    private final ObjectMapper objectMapper;

    /**
     * Creates the service.
     *
     * @param store where decisions are kept
     * @param trail the screenings decisions are taken on
     * @param recorder stores each decision and review in the audit trail
     * @param index the loaded records, for the digest of a decided record
     * @param secondReview which decisions a second person must approve: {@code none}, {@code
     *     cleared} or {@code all}; {@code null} means none
     * @param objectMapper reads stored screening results
     */
    public AlertDecisions(
            AlertDecisionStore store,
            AuditTrail trail,
            AuditRecorder recorder,
            EntityIndex index,
            String secondReview,
            ObjectMapper objectMapper) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.trail = Objects.requireNonNull(trail, "trail must not be null");
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.index = Objects.requireNonNull(index, "index must not be null");
        this.secondReview = secondReviewMode(secondReview);
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    /**
     * Takes a decision on one hit of a stored screening.
     *
     * @param screeningId the audit record of the screening
     * @param list the hit record's list
     * @param entityId the hit record's id
     * @param decision {@code CONFIRMED} or {@code CLEARED}
     * @param note why; required
     * @param actor who decides; required
     * @return the stored decision
     */
    public AlertDecision decide(
            UUID screeningId,
            String list,
            String entityId,
            String decision,
            String note,
            String actor) {
        String who = required(actor, "X-Sieve-Actor header naming who decides");
        String why = required(note, "note");
        String what = required(decision, "decision").toUpperCase(Locale.ROOT);
        if (!what.equals(AlertDecision.CONFIRMED) && !what.equals(AlertDecision.CLEARED)) {
            throw bad("decision must be CONFIRMED or CLEARED");
        }
        AuditEntry screening =
                trail.find(screeningId)
                        .orElseThrow(
                                () ->
                                        new StoreRequestException(
                                                StoreRequestException.NOT_FOUND,
                                                "No screening "
                                                        + screeningId
                                                        + " in the audit trail"))
                        .entry();
        if (!DECIDABLE.contains(screening.kind())) {
            throw bad("Decisions on " + screening.kind() + " screenings are not supported");
        }
        if (screening.reference() == null || screening.reference().isBlank()) {
            throw bad(
                    "The screening has no customer reference; screen with an X-Sieve-Reference"
                            + " header so the decision can apply to that customer");
        }
        Map<String, Object> hit = hitOf(screening, list, entityId);
        SanctionedEntity record =
                index.findById(entityId)
                        .filter(e -> e.listSource().name().equals(list))
                        .orElse(null);
        String digest = record == null ? null : digest(record);
        boolean needsReview = needsReview(secondReview, what);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("screeningId", screeningId.toString());
        request.put("list", list);
        request.put("entityId", entityId);
        request.put("decision", what);
        request.put("note", why);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("decisionId", id.toString());
        result.put("needsReview", needsReview);
        result.put("recordDigest", digest);
        UUID auditId =
                recorder.recordResult(
                                "DECISION",
                                new Caller(who, screening.reference()),
                                list + "/" + entityId,
                                request,
                                0.0,
                                what,
                                1,
                                hit.get("score") instanceof Number n ? n.doubleValue() : null,
                                result,
                                0)
                        .orElse(null);
        AlertDecision d =
                new AlertDecision(
                        id,
                        now,
                        screening.reference(),
                        list,
                        entityId,
                        record != null ? record.primaryName().fullName() : (String) hit.get("name"),
                        digest,
                        what,
                        why,
                        who,
                        screeningId,
                        needsReview,
                        auditId,
                        null);
        store.insert(d);
        log.info(
                "Hit decision [id={}, reference={}, hit={}, decision={}, by={}, needsReview={}]",
                id,
                d.reference(),
                d.key(),
                what,
                who,
                needsReview);
        return d;
    }

    /**
     * Approves or rejects a decision waiting for a second reviewer.
     *
     * @param decisionId the decision
     * @param approved whether it is approved
     * @param note the reviewer's note, may be {@code null}
     * @param actor who reviews; required and not the person who decided
     * @return the decision with its review
     */
    public AlertDecision review(UUID decisionId, boolean approved, String note, String actor) {
        String who = required(actor, "X-Sieve-Actor header naming who reviews");
        AlertDecision d =
                store.find(decisionId)
                        .orElseThrow(
                                () ->
                                        new StoreRequestException(
                                                StoreRequestException.NOT_FOUND,
                                                "No decision " + decisionId));
        if (!d.needsReview()) {
            throw conflict("This decision needs no review");
        }
        if (d.review() != null) {
            throw conflict("This decision was already reviewed");
        }
        if (d.decidedBy().equalsIgnoreCase(who)) {
            throw conflict("The second reviewer must be someone other than " + d.decidedBy());
        }
        UUID reviewId = UUID.randomUUID();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("decisionId", decisionId.toString());
        request.put("approved", approved);
        request.put("note", note);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", reviewId.toString());
        result.put("decision", d.decision());
        result.put("decidedBy", d.decidedBy());
        UUID auditId =
                recorder.recordResult(
                                "DECISION_REVIEW",
                                new Caller(who, d.reference()),
                                d.key(),
                                request,
                                0.0,
                                approved ? "APPROVED" : "REJECTED",
                                1,
                                null,
                                result,
                                0)
                        .orElse(null);
        DecisionReview review =
                new DecisionReview(
                        reviewId,
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        who,
                        approved,
                        note == null || note.isBlank() ? null : note.strip(),
                        auditId);
        if (!store.insertReview(decisionId, review)) {
            throw conflict("This decision was already reviewed");
        }
        log.info("Hit decision reviewed [id={}, approved={}, by={}]", decisionId, approved, who);
        return store.find(decisionId).orElseThrow();
    }

    /**
     * How a decision marks one hit.
     *
     * @param decision the decision in force for the customer on the hit's record
     * @param recordChanged whether the list changed the record since the decision
     * @param open whether the hit still alerts; only an unchanged clearance stops it
     */
    public record HitMark(AlertDecision decision, boolean recordChanged, boolean open) {}

    /**
     * The decisions in force for the customer named in a screening, for marking its hits. Empty
     * without a reference or when the decisions cannot be read, so the response stays unmarked.
     *
     * @param reference the customer, from {@code X-Sieve-Reference}, may be {@code null}
     * @return the decisions by {@code LIST/id}, or empty
     */
    public Optional<Map<String, AlertDecision>> forMarking(String reference) {
        if (reference == null || reference.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(store.inForce(reference.strip()));
        } catch (RuntimeException e) {
            log.warn("Reading hit decisions failed [reference={}]", reference, e);
            return Optional.empty();
        }
    }

    /**
     * How the decisions mark one hit.
     *
     * @param decisions from {@link #forMarking(String)}
     * @param e the hit's record, may be {@code null}
     * @return the mark, or {@code null} when no decision applies (the hit alerts)
     */
    public static HitMark markOf(Map<String, AlertDecision> decisions, SanctionedEntity e) {
        AlertDecision d = e == null ? null : decisions.get(e.listSource().name() + "/" + e.id());
        if (d == null) {
            return null;
        }
        String digest = digest(e);
        return new HitMark(d, !Objects.equals(d.recordDigest(), digest), !d.clears(digest));
    }

    /**
     * Whether a decision needs a second reviewer under a review mode.
     *
     * @param secondReview {@code none}, {@code cleared} or {@code all}; {@code null} means none
     * @param decision {@code CONFIRMED} or {@code CLEARED}
     * @return {@code true} when it does
     */
    public static boolean needsReview(String secondReview, String decision) {
        String mode = secondReviewMode(secondReview);
        return mode.equals("all")
                || (mode.equals("cleared") && AlertDecision.CLEARED.equals(decision));
    }

    private static String secondReviewMode(String value) {
        String mode =
                value == null || value.isBlank() ? "none" : value.strip().toLowerCase(Locale.ROOT);
        if (!mode.equals("none") && !mode.equals("cleared") && !mode.equals("all")) {
            throw new IllegalArgumentException(
                    "second review must be none, cleared or all, not " + value);
        }
        return mode;
    }

    /**
     * The decisions in force for a customer, by {@code LIST/id}; empty when they cannot be read.
     *
     * @param reference the customer
     * @return the decisions
     */
    public Map<String, AlertDecision> inForce(String reference) {
        try {
            return store.inForce(reference);
        } catch (RuntimeException e) {
            log.warn("Reading hit decisions failed [reference={}]", reference, e);
            return Map.of();
        }
    }

    /**
     * The digest a decision keeps for a record.
     *
     * @param e the record
     * @return 16 hex digits
     */
    public static String digest(SanctionedEntity e) {
        return String.format("%016x", EntityDigest.of(e));
    }

    private Map<String, Object> hitOf(AuditEntry screening, String list, String entityId) {
        List<Map<String, Object>> hits;
        try {
            hits = objectMapper.readValue(screening.result(), HITS);
        } catch (IOException e) {
            throw new IllegalStateException("Stored screening result cannot be read", e);
        }
        return hits.stream()
                .filter(
                        h ->
                                Objects.equals(String.valueOf(h.get("entityId")), entityId)
                                        && Objects.equals(String.valueOf(h.get("list")), list))
                .findFirst()
                .orElseThrow(() -> bad(list + "/" + entityId + " is not a hit of that screening"));
    }

    private static String required(String value, String what) {
        if (value == null || value.isBlank()) {
            throw bad(what + " is required");
        }
        return value.strip();
    }

    private static StoreRequestException bad(String message) {
        return new StoreRequestException(StoreRequestException.BAD_REQUEST, message);
    }

    private static StoreRequestException conflict(String message) {
        return new StoreRequestException(StoreRequestException.CONFLICT, message);
    }
}
