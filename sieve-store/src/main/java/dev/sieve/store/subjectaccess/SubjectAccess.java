package dev.sieve.store.subjectaccess;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.audit.AuditEntry;
import dev.sieve.store.audit.AuditRecord;
import dev.sieve.store.audit.AuditRecorder;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisionStore;
import dev.sieve.store.monitoring.MonitoredCustomer;
import dev.sieve.store.monitoring.MonitoringEvent;
import dev.sieve.store.monitoring.MonitoringHit;
import dev.sieve.store.monitoring.MonitoringStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Drafts the answer to a data subject access request (Article 15 GDPR and UK GDPR) from what a
 * Sieve server holds about a customer: screenings in the audit trail, decisions on their alerts,
 * and their monitoring entry and changes.
 *
 * <p>The analyst first lists what is held ({@link #find}), then makes the report ({@link #report})
 * naming the items to withhold, such as anything that would reveal a suspicion report (the crime
 * exemption in Schedule 2 of the UK Data Protection Act 2018, and the confidentiality of suspicious
 * activity reports in most AML regimes), and the items found by name that are about someone else.
 * Withheld and excluded items leave no trace in the report. The firm's own record of what was
 * disclosed and withheld goes into the audit trail as a {@code SUBJECT_ACCESS} record.
 *
 * <p>The report is a draft for a person to check and send; it does not decide what the law lets the
 * firm hold back.
 */
public class SubjectAccess {

    /** The audit record kind of an answered request. */
    public static final String KIND = "SUBJECT_ACCESS";

    /** The most stored items one request reads. */
    static final int MAX_ITEMS = 2000;

    private static final Logger log = LoggerFactory.getLogger(SubjectAccess.class);
    private static final TypeReference<Object> ANY = new TypeReference<>() {};

    /** Audit kinds that are not screenings of the customer: they are read from their own stores. */
    private static final Set<String> NOT_SCREENINGS = Set.of("DECISION", "DECISION_REVIEW", KIND);

    /** Request fields that name a category of data, and the category's name on the letter. */
    private static final Map<String, String> CATEGORIES = categories();

    private final AuditTrail trail;
    private final AlertDecisionStore decisions;
    private final MonitoringStore monitoring;
    private final AuditRecorder recorder;
    private final ObjectMapper objectMapper;
    private final int retentionDays;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param trail the screenings
     * @param decisions the decisions on their alerts
     * @param monitoring the monitored customers
     * @param recorder stores the record of each answer
     * @param objectMapper reads stored JSON and hashes the report
     * @param retentionDays the audit retention setting, 0 when records are kept until removed
     * @param clock the time
     */
    public SubjectAccess(
            AuditTrail trail,
            AlertDecisionStore decisions,
            MonitoringStore monitoring,
            AuditRecorder recorder,
            ObjectMapper objectMapper,
            int retentionDays,
            Clock clock) {
        this.trail = Objects.requireNonNull(trail, "trail must not be null");
        this.decisions = Objects.requireNonNull(decisions, "decisions must not be null");
        this.monitoring = Objects.requireNonNull(monitoring, "monitoring must not be null");
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.retentionDays = Math.max(0, retentionDays);
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Lists what is held about the requester, for the analyst to review.
     *
     * @param request the request; needs a received date and a reference or a name
     * @return the items, oldest first
     * @throws StoreRequestException 400 when the request lacks what the search needs
     */
    public SubjectAccessItems find(SubjectAccessRequest request) {
        LocalDate received = receivedOn(request);
        Found found = collect(request);
        return new SubjectAccessItems(
                found.items(), received.plusMonths(1).toString(), found.truncated());
    }

    /**
     * Makes the report and records the answer in the audit trail.
     *
     * @param request the request with the analyst's choices
     * @param actor who made it, from {@code X-Sieve-Actor}; may be {@code null}
     * @return the report and the firm's record of it
     * @throws StoreRequestException 400 when the request is incomplete or names unknown items
     */
    public SubjectAccessResult report(SubjectAccessRequest request, String actor) {
        if (request.subjectName() == null) {
            throw bad("subjectName is required");
        }
        LocalDate received = receivedOn(request);
        Found found = collect(request);
        Set<String> known = new LinkedHashSet<>();
        found.items().forEach(i -> known.add(i.id()));
        List<String> unknown = new ArrayList<>();
        for (String id : concat(request.withhold(), request.exclude())) {
            if (!known.contains(id)) {
                unknown.add(id);
            }
        }
        if (!unknown.isEmpty()) {
            throw bad("Unknown item ids: " + String.join(", ", unknown));
        }
        Set<String> left = new LinkedHashSet<>(request.withhold());
        left.addAll(request.exclude());
        List<SubjectAccessItem> disclosed = new ArrayList<>();
        List<String> unchecked = new ArrayList<>();
        for (SubjectAccessItem item : found.items()) {
            if (left.contains(item.id())) {
                continue;
            }
            if (item.check() != null) {
                unchecked.add(item.id());
            }
            disclosed.add(item.forSubject());
        }
        String reportId = UUID.randomUUID().toString();
        SubjectAccessReport report =
                new SubjectAccessReport(
                        reportId,
                        Instant.now(clock).toString(),
                        "DRAFT",
                        request.subjectName(),
                        received.toString(),
                        received.plusMonths(1).toString(),
                        orPlaceholder(request.controller(), "[controller]"),
                        orPlaceholder(request.contact(), "[contact]"),
                        request.note(),
                        sections(request, disclosed),
                        disclosed);
        String hash = AuditRecord.sha256(json(report));
        List<String> disclosedIds = disclosed.stream().map(SubjectAccessItem::id).toList();
        Map<String, Object> asked = new LinkedHashMap<>();
        asked.put("receivedOn", received.toString());
        asked.put("references", request.references());
        asked.put("names", request.names());
        asked.put("withheld", request.withhold());
        asked.put("excluded", request.exclude());
        Map<String, Object> answered = new LinkedHashMap<>();
        answered.put("reportId", reportId);
        answered.put("contentHash", hash);
        answered.put("disclosed", disclosedIds);
        answered.put("truncated", found.truncated());
        Optional<UUID> auditId =
                recorder.recordResult(
                        KIND,
                        new AuditRecorder.Caller(
                                actor,
                                request.references().isEmpty()
                                        ? null
                                        : request.references().get(0)),
                        request.subjectName(),
                        asked,
                        1.0,
                        "ANSWERED",
                        disclosed.size(),
                        null,
                        answered,
                        0);
        log.info(
                "Subject access report made [reportId={}, disclosed={}, withheld={}, excluded={}]",
                reportId,
                disclosed.size(),
                request.withhold().size(),
                request.exclude().size());
        return new SubjectAccessResult(
                report,
                new SubjectAccessResult.Internal(
                        auditId.map(UUID::toString).orElse(null),
                        hash,
                        disclosedIds,
                        request.withhold(),
                        request.exclude(),
                        unchecked,
                        found.truncated()));
    }

    private record Found(List<SubjectAccessItem> items, boolean truncated) {}

    private Found collect(SubjectAccessRequest request) {
        if (request.references().isEmpty() && request.names().isEmpty()) {
            throw bad("Give at least one customer reference or name");
        }
        Map<String, SubjectAccessItem> items = new LinkedHashMap<>();
        boolean truncated = false;
        for (String reference : request.references()) {
            truncated |=
                    screenings(
                            new AuditTrail.AuditFilter(null, null, null, null, null, reference),
                            null,
                            items);
            List<AlertDecision> found = decisions.list(reference, false, null, MAX_ITEMS);
            truncated |= found.size() >= MAX_ITEMS;
            for (AlertDecision d : found) {
                items.putIfAbsent("decision:" + d.id(), decision(d));
            }
            Optional<MonitoredCustomer> customer = monitoring.find(reference);
            if (customer.isPresent()) {
                SubjectAccessItem item = monitored(customer.get(), monitoring.hits(reference));
                items.putIfAbsent(item.id(), item);
            }
            List<MonitoringEvent> events = monitoring.events(reference, null, MAX_ITEMS);
            truncated |= events.size() >= MAX_ITEMS;
            for (MonitoringEvent e : events) {
                items.putIfAbsent("monitoring-change:" + e.id(), change(e));
            }
        }
        for (String name : request.names()) {
            truncated |=
                    screenings(
                            new AuditTrail.AuditFilter(null, null, name, null, null, null),
                            "Found by name: confirm it is about the requester",
                            items);
        }
        List<SubjectAccessItem> sorted = new ArrayList<>(items.values());
        sorted.sort(Comparator.comparing(SubjectAccessItem::at));
        return new Found(sorted, truncated);
    }

    private boolean screenings(
            AuditTrail.AuditFilter filter, String check, Map<String, SubjectAccessItem> into) {
        List<AuditRecord> records = trail.list(filter, null, MAX_ITEMS);
        for (AuditRecord r : records) {
            AuditEntry e = r.entry();
            if (NOT_SCREENINGS.contains(e.kind())) {
                continue;
            }
            into.putIfAbsent("screening:" + e.id(), screening(e, check));
        }
        return records.size() >= MAX_ITEMS;
    }

    private SubjectAccessItem screening(AuditEntry e, String check) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("kind", e.kind());
        data.put("screened", e.query());
        data.put("submitted", parse(e.request()));
        data.put("outcome", e.outcome());
        data.put("matchCount", e.matchCount());
        if (e.topScore() != null) {
            data.put("topScore", e.topScore());
        }
        data.put("threshold", e.threshold());
        List<Map<String, Object>> matches = new ArrayList<>();
        collectMatches(parse(e.result()), matches);
        data.put("matches", matches);
        data.put("listVersion", e.datasetVersion());
        data.put("software", e.algorithmVersion());
        String summary =
                kindLabel(e.kind())
                        + " of \""
                        + e.query()
                        + "\": "
                        + e.outcome()
                        + (e.matchCount() > 0 ? " (" + e.matchCount() + " possible matches)" : "");
        return new SubjectAccessItem(
                "screening:" + e.id(),
                "SCREENING",
                e.recordedAt().toString(),
                e.reference(),
                summary,
                data,
                check);
    }

    private static SubjectAccessItem decision(AlertDecision d) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", d.list());
        data.put("entityId", d.entityId());
        data.put("listedName", d.entityName());
        data.put("decision", d.decision());
        data.put("reason", d.note());
        if (d.review() != null) {
            data.put("secondReview", d.review().approved() ? "APPROVED" : "REJECTED");
            data.put("reviewedAt", d.review().reviewedAt().toString());
        } else if (d.needsReview()) {
            data.put("secondReview", "PENDING");
        }
        String summary =
                ("CONFIRMED".equals(d.decision()) ? "Alert confirmed" : "Alert cleared")
                        + " against "
                        + d.entityName()
                        + " ("
                        + d.list()
                        + ")";
        return new SubjectAccessItem(
                "decision:" + d.id(),
                "DECISION",
                d.decidedAt().toString(),
                d.reference(),
                summary,
                data,
                "Holds an analyst's own words: check them before disclosing");
    }

    private static SubjectAccessItem monitored(MonitoredCustomer c, List<MonitoringHit> hits) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("submitted", c.request());
        data.put("monitoredSince", c.addedAt().toString());
        if (c.lastScreenedAt() != null) {
            data.put("lastScreenedAt", c.lastScreenedAt().toString());
        }
        List<Map<String, Object>> current = new ArrayList<>();
        for (MonitoringHit h : hits) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("list", h.list());
            m.put("entityId", h.entityId());
            m.put("name", h.name());
            m.put("score", h.score());
            current.add(m);
        }
        data.put("currentMatches", current);
        return new SubjectAccessItem(
                "monitoring:" + c.reference(),
                "MONITORING",
                c.addedAt().toString(),
                c.reference(),
                "Ongoing screening of your details whenever the lists change",
                data,
                null);
    }

    private static SubjectAccessItem change(MonitoringEvent e) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("change", e.change());
        data.put("list", e.list());
        data.put("entityId", e.entityId());
        data.put("name", e.name());
        if (e.score() != null) {
            data.put("score", e.score());
        }
        data.put("cleared", e.cleared());
        return new SubjectAccessItem(
                "monitoring-change:" + e.id(),
                "MONITORING_CHANGE",
                e.at().toString(),
                e.reference(),
                "Monitoring found a " + e.change() + " possible match: " + e.name(),
                data,
                null);
    }

    private List<SubjectAccessReport.Section> sections(
            SubjectAccessRequest request, List<SubjectAccessItem> items) {
        boolean screened = items.stream().anyMatch(i -> i.type().equals("SCREENING"));
        boolean decided = items.stream().anyMatch(i -> i.type().equals("DECISION"));
        boolean monitored = items.stream().anyMatch(i -> i.type().startsWith("MONITORING"));
        List<SubjectAccessReport.Section> s = new ArrayList<>();
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)",
                        "Whether we process your data",
                        items.isEmpty()
                                ? "We searched our screening records and found no personal data"
                                        + " about you."
                                : "Yes. We hold the personal data set out in the copy below."));
        if (items.isEmpty()) {
            s.add(rights());
            s.add(complaint(request));
            return s;
        }
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(a)",
                        "Why we use it",
                        "To check our customers and the people connected to them against"
                                + " sanctions, politically exposed person and other official"
                                + " lists, as anti-money-laundering, counter-terrorist financing"
                                + " and sanctions law requires us to, and to keep a record that"
                                + " we did."));
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(b)",
                        "What data we hold",
                        sentence(categories(items, screened, decided, monitored))));
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(c)",
                        "Who receives it",
                        request.recipients() != null
                                ? request.recipients()
                                : "Staff of "
                                        + orPlaceholder(request.controller(), "[controller]")
                                        + " who handle screening alerts, and public authorities"
                                        + " where the law requires us to share it."));
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(d)",
                        "How long we keep it",
                        request.retention() != null
                                ? request.retention()
                                : retentionDays > 0
                                        ? "Screening records are deleted "
                                                + retentionDays
                                                + " days after they are made."
                                        : "As long as our record-keeping duties under"
                                                + " anti-money-laundering law require, usually"
                                                + " five years after our business relationship"
                                                + " with you ends."));
        s.add(rights());
        s.add(complaint(request));
        Set<String> lists = lists(items);
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(g)",
                        "Where it comes from",
                        "The details we screened came from you, or from the records we hold"
                                + " about our relationship with you."
                                + (lists.isEmpty()
                                        ? ""
                                        : " Possible matches come from official lists published"
                                                + " by public authorities: "
                                                + String.join(", ", lists)
                                                + ".")));
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(1)(h)",
                        "Automated processing",
                        "Your details are compared with the lists automatically. Names are"
                                + " scored for similarity, and a score at or above the"
                                + " threshold shown with each screening raises an alert; dates"
                                + " of birth, countries and identifiers, where given, raise or"
                                + " lower the score."
                                + (decided
                                        ? " Alerts were reviewed by a member of staff, whose"
                                                + " decisions are shown below."
                                        : " An alert is reviewed by a member of staff before"
                                                + " any decision about you is taken.")
                                + " We do not take decisions about you based solely on this"
                                + " automated comparison."));
        s.add(
                new SubjectAccessReport.Section(
                        "Art. 15(3)",
                        "Copy of your data",
                        "The copy below lists each record we hold, oldest first. Where a record"
                                + " names a person on an official list, that is the published"
                                + " list entry your details were compared with; it does not"
                                + " mean you are that person."));
        return s;
    }

    private static SubjectAccessReport.Section rights() {
        return new SubjectAccessReport.Section(
                "Art. 15(1)(e)",
                "Your rights",
                "You can ask us to correct data that is wrong, to erase it, or to restrict how"
                        + " we use it, and you can object to our use of it. Some of these"
                        + " rights are limited while the law requires us to keep the records.");
    }

    private static SubjectAccessReport.Section complaint(SubjectAccessRequest request) {
        return new SubjectAccessReport.Section(
                "Art. 15(1)(f)",
                "Complaints",
                request.supervisoryAuthority() != null
                        ? "You can complain to " + request.supervisoryAuthority() + "."
                        : "You can complain to the data protection supervisory authority of"
                                + " the country where you live or work.");
    }

    private static List<String> categories(
            List<SubjectAccessItem> items, boolean screened, boolean decided, boolean monitored) {
        Set<String> found = new LinkedHashSet<>();
        for (SubjectAccessItem i : items) {
            if ("WALLET".equals(i.data().get("kind"))) {
                found.add(CATEGORIES.get("wallets"));
            } else {
                collectCategories(i.data().get("submitted"), found);
            }
        }
        List<String> out = new ArrayList<>();
        if (found.isEmpty() && screened) {
            out.add("your name");
        } else {
            CATEGORIES.values().stream().distinct().filter(found::contains).forEach(out::add);
        }
        if (screened) {
            out.add("the results of screening those details, with similarity scores");
        }
        if (decided) {
            out.add("our staff's decisions on the alerts, with their reasons");
        }
        if (monitored) {
            out.add("the results of ongoing screening");
        }
        return out;
    }

    private static String sentence(List<String> parts) {
        String text = String.join("; ", parts) + ".";
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static void collectCategories(Object node, Set<String> into) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String category = CATEGORIES.get(String.valueOf(e.getKey()));
                if (category != null && present(e.getValue())) {
                    into.add(category);
                }
                collectCategories(e.getValue(), into);
            }
        } else if (node instanceof Collection<?> list) {
            list.forEach(v -> collectCategories(v, into));
        }
    }

    private static boolean present(Object v) {
        return v != null
                && !(v instanceof String s && s.isBlank())
                && !(v instanceof Collection<?> c && c.isEmpty());
    }

    private static Set<String> lists(List<SubjectAccessItem> items) {
        Set<String> lists = new TreeSet<>();
        for (SubjectAccessItem i : items) {
            Object l = i.data().get("list");
            if (l != null) {
                lists.add(String.valueOf(l));
            }
            for (String key : List.of("matches", "currentMatches")) {
                if (i.data().get(key) instanceof Collection<?> matches) {
                    for (Object m : matches) {
                        if (m instanceof Map<?, ?> hit && hit.get("list") != null) {
                            lists.add(String.valueOf(hit.get("list")));
                        }
                    }
                }
            }
        }
        return lists;
    }

    /** Finds every list hit in a stored result, whatever shape the screening kind gives it. */
    static void collectMatches(Object node, List<Map<String, Object>> into) {
        if (node instanceof Map<?, ?> map) {
            Object list = map.get("list");
            Object id = map.containsKey("entityId") ? map.get("entityId") : map.get("id");
            Object name = map.get("name");
            if (list instanceof String && id != null && name != null) {
                Map<String, Object> hit = new LinkedHashMap<>();
                hit.put("list", list);
                hit.put("entityId", String.valueOf(id));
                hit.put("name", name);
                if (map.get("score") instanceof Number score) {
                    hit.put("score", score);
                }
                into.add(hit);
                return;
            }
            map.values().forEach(v -> collectMatches(v, into));
        } else if (node instanceof Collection<?> list) {
            list.forEach(v -> collectMatches(v, into));
        }
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "NAME", "BATCH_NAME" -> "Name screening";
            case "IDENTIFIER" -> "Identifier screening";
            case "ADDRESS" -> "Address screening";
            case "WALLET" -> "Wallet screening";
            case "ONBOARDING" -> "Onboarding screening";
            case "MONITORING" -> "Monitoring re-screening";
            default -> "Screening";
        };
    }

    private Object parse(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, ANY);
        } catch (JsonProcessingException e) {
            return json;
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Report cannot be written as JSON", e);
        }
    }

    private static LocalDate receivedOn(SubjectAccessRequest request) {
        if (request.receivedOn() == null) {
            throw bad("receivedOn is required (YYYY-MM-DD)");
        }
        try {
            return LocalDate.parse(request.receivedOn());
        } catch (DateTimeParseException e) {
            throw bad("receivedOn must be a date, YYYY-MM-DD");
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private static String orPlaceholder(String value, String placeholder) {
        return value == null ? placeholder : value;
    }

    private static StoreRequestException bad(String message) {
        return new StoreRequestException(StoreRequestException.BAD_REQUEST, message);
    }

    private static Map<String, String> categories() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("name", "your name");
        m.put("aliases", "other names you use");
        m.put("dateOfBirth", "your date of birth");
        m.put("placeOfBirth", "your place of birth");
        m.put("gender", "your gender");
        m.put("nationality", "your nationality or country");
        m.put("country", "your nationality or country");
        m.put("countries", "your nationality or country");
        m.put("identifiers", "identity document or registration numbers");
        m.put("identifier", "identity document or registration numbers");
        m.put("address", "your address");
        m.put("addresses", "your address");
        m.put("wallets", "crypto wallet addresses");
        m.put("wallet", "crypto wallet addresses");
        m.put("relatedParties", "the people and companies connected to you that we screened");
        return m;
    }
}
