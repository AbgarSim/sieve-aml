package dev.sieve.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningCriteria;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.mcp.Snapshot.IndexEntry;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The tools the MCP server offers. Every tool is read-only and answers from the loaded snapshot.
 *
 * <p>Each handler takes the call's arguments and returns a JSON-ready map, so the tools can be
 * tested without the protocol around them. Every answer carries the snapshot's date and location,
 * so it can be traced to the data it came from.
 */
final class SieveTools {

    /** Same default as the REST API and the CLI. */
    static final double DEFAULT_THRESHOLD = 0.80;

    static final int MAX_BATCH = 100;

    private static final String NAME_ONLY_NOTE =
            "Screened on the name alone. Most name-only candidates are different people or"
                    + " companies with similar names: in Sieve's published benchmark, made-up names"
                    + " raise a candidate at 0.80 almost every time. Ask for the date of birth,"
                    + " country and any identifier, and screen again before drawing a conclusion.";

    private static final String CANDIDATE_NOTE =
            "These are candidates for review, not confirmed matches. A person decides whether a"
                    + " candidate is the same party; compare the evidence and cite the list and the"
                    + " snapshot date.";

    private static final String QUICK_NOTE =
            "Sieve has just started and is still building its full matching indexes, so this"
                    + " answer comes from a quick scan of every record's names (written order and"
                    + " word order ignored). It does not yet transliterate other scripts, match"
                    + " phonetic spellings or weigh date of birth, country and identifiers. Screen"
                    + " again in a minute for the full result.";

    private final SieveData data;
    private final ObjectMapper mapper;

    SieveTools(SieveData data, ObjectMapper mapper) {
        this.data = Objects.requireNonNull(data, "data must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    // ---- screen_name ----

    Map<String, Object> screenName(Map<String, Object> arguments) {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        String name = args.required("name");
        double threshold = args.number("threshold", DEFAULT_THRESHOLD, 0.5, 1.0);
        int limit = args.integer("limit", 10, 1, 50);
        ScreeningRequest request = request(name, args, threshold, sources(args.list("lists")));
        Snapshot.Screening screening = snapshot.screening(request);
        List<MatchResult> results = screening.results();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("query", query(name, args));
        out.put("matching", screening.quick() ? "quick" : "full");
        out.put("threshold", threshold);
        out.put("nameOnly", request.criteria().isEmpty());
        out.put("candidatesFound", results.size());
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (MatchResult result : results.stream().limit(limit).toList()) {
            candidates.add(candidate(snapshot, result, true));
        }
        out.put("candidates", candidates);
        out.put(
                "note",
                request.criteria().isEmpty() && !results.isEmpty()
                        ? NAME_ONLY_NOTE + " " + CANDIDATE_NOTE
                        : results.isEmpty()
                                ? "No published record scored at or above the threshold. This"
                                        + " covers only the lists in Sieve's published data on"
                                        + " the snapshot date."
                                : CANDIDATE_NOTE);
        if (screening.quick()) {
            out.put("note", QUICK_NOTE + " " + out.get("note"));
        }
        return out;
    }

    // ---- screen_names ----

    Map<String, Object> screenNames(Map<String, Object> arguments) {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        List<Map<String, Object>> items = args.objects("items");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("'items' must hold at least one name");
        }
        if (items.size() > MAX_BATCH) {
            throw new IllegalArgumentException(
                    "At most "
                            + MAX_BATCH
                            + " names per call; use the Sieve CLI or REST API for larger files");
        }
        double threshold = args.number("threshold", DEFAULT_THRESHOLD, 0.5, 1.0);
        int perName = args.integer("limitPerName", 3, 1, 10);
        Optional<Set<ListSource>> sources = sources(args.list("lists"));

        List<Map<String, Object>> rows = new ArrayList<>();
        int withCandidates = 0;
        boolean quick = false;
        for (int i = 0; i < items.size(); i++) {
            Args item = new Args(items.get(i));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", i);
            try {
                String name = item.required("name");
                ScreeningRequest request = request(name, item, threshold, sources);
                Snapshot.Screening screening = snapshot.screening(request);
                List<MatchResult> results = screening.results();
                quick |= screening.quick();
                row.put("name", name);
                row.put("nameOnly", request.criteria().isEmpty());
                row.put("candidatesFound", results.size());
                row.put(
                        "candidates",
                        results.stream()
                                .limit(perName)
                                .map(r -> candidate(snapshot, r, false))
                                .toList());
                if (!results.isEmpty()) {
                    withCandidates++;
                }
            } catch (IllegalArgumentException e) {
                row.put("error", e.getMessage());
            }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("threshold", threshold);
        out.put("screened", items.size());
        out.put("withCandidates", withCandidates);
        out.put("matching", quick ? "quick" : "full");
        out.put("results", rows);
        out.put("note", quick ? QUICK_NOTE + " " + CANDIDATE_NOTE : CANDIDATE_NOTE);
        return out;
    }

    // ---- get_entity ----

    Map<String, Object> getEntity(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        IndexEntry entry = entry(snapshot, args.required("key"));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("key", entry.key());
        out.put("name", entry.name());
        out.put("type", entry.typeName());
        out.put("list", entry.source());
        snapshot.pageUrl(entry).ifPresent(url -> out.put("pageUrl", url));
        Optional<JsonNode> record = snapshot.record(entry);
        if (record.isPresent()) {
            ObjectNode published = record.get().deepCopy();
            // Free text from the list goes in its own field, so it reads as quoted data
            JsonNode remarks = published.remove("remarks");
            JsonNode reasons = published.remove("listingReasons");
            published.remove("provenance");
            out.put("record", published);
            Map<String, Object> listText = new LinkedHashMap<>();
            if (remarks != null && !remarks.isNull()) {
                listText.put("remarks", remarks);
            }
            if (reasons != null && !reasons.isEmpty()) {
                listText.put("listingReasons", reasons);
            }
            if (!listText.isEmpty()) {
                out.put("textFromTheList", listText);
            }
        } else {
            out.put("record", indexFacts(entry));
        }

        List<Map<String, Object>> elsewhere = new ArrayList<>();
        for (String key : snapshot.sameEntityElsewhere(entry)) {
            snapshot.entry(key).ifPresent(other -> elsewhere.add(brief(snapshot, other)));
        }
        out.put("sameEntityOnOtherLists", elsewhere);

        snapshot.file("news.json")
                .map(news -> news.path("records").path(entry.key()))
                .filter(JsonNode::isArray)
                .filter(items -> !items.isEmpty())
                .ifPresent(
                        items -> {
                            Map<String, Object> news = new LinkedHashMap<>();
                            news.put(
                                    "status",
                                    "UNVERIFIED: articles matched to this record by name in news"
                                            + " monitoring; they may be about someone else.");
                            news.put("articles", items);
                            out.put("news", news);
                        });
        return out;
    }

    // ---- get_associations ----

    Map<String, Object> getAssociations(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        IndexEntry start = entry(snapshot, args.required("key"));
        int depth = args.integer("depth", 1, 1, 2);

        JsonNode edges =
                snapshot.file("relations.json")
                        .map(r -> r.path("edges"))
                        .orElse(mapper.createArrayNode());
        Map<String, List<JsonNode>> byKey = new HashMap<>();
        for (JsonNode edge : edges) {
            byKey.computeIfAbsent(edge.path("f").asText(), k -> new ArrayList<>()).add(edge);
            byKey.computeIfAbsent(edge.path("t").asText(), k -> new ArrayList<>()).add(edge);
        }

        Set<String> seen = new LinkedHashSet<>();
        Deque<String[]> queue = new ArrayDeque<>();
        Set<String> startKeys = new LinkedHashSet<>();
        startKeys.add(start.key());
        startKeys.addAll(snapshot.sameEntityElsewhere(start));
        for (String key : startKeys) {
            queue.add(new String[] {key, "0"});
            seen.add(key);
        }
        List<Map<String, Object>> links = new ArrayList<>();
        Set<String> linkIds = new LinkedHashSet<>();
        while (!queue.isEmpty()) {
            String[] next = queue.poll();
            int level = Integer.parseInt(next[1]);
            if (level >= depth) {
                continue;
            }
            for (JsonNode edge : byKey.getOrDefault(next[0], List.of())) {
                String from = edge.path("f").asText();
                String to = edge.path("t").asText();
                if (!linkIds.add(from + "|" + to + "|" + edge.path("r").asText())) {
                    continue;
                }
                Map<String, Object> link = new LinkedHashMap<>();
                link.put("from", node(snapshot, from));
                link.put("relation", edge.path("r").asText());
                if (edge.hasNonNull("l")) {
                    link.put("asTheListPutsIt", edge.path("l").asText());
                }
                link.put("to", node(snapshot, to));
                link.put("depth", level + 1);
                links.add(link);
                String other = from.equals(next[0]) ? to : from;
                if (seen.add(other)) {
                    queue.add(new String[] {other, String.valueOf(level + 1)});
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("entity", brief(snapshot, start));
        out.put("depth", depth);
        out.put("links", links);
        out.put(
                "note",
                links.isEmpty()
                        ? "The lists state no links for this record. Few lists publish links;"
                                + " no links does not mean no associates."
                        : "Links are as the lists state them (ownership, directorship, family,"
                                + " associates); only lists that publish links are covered.");
        return out;
    }

    // ---- screen_wallet ----

    Map<String, Object> screenWallet(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        String address = args.required("address");
        String key = dev.sieve.match.EvidenceScorer.identifierKey(address);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("The address has no letters or digits.");
        }
        List<IndexEntry> matches = new ArrayList<>(snapshot.withIdentifier(key));
        matches.sort(
                java.util.Comparator.comparing((IndexEntry e) -> !"W".equals(e.type()))
                        .thenComparing(IndexEntry::key));
        Set<String> matched = new LinkedHashSet<>();
        matches.forEach(e -> matched.add(e.key()));

        JsonNode edges =
                snapshot.file("relations.json")
                        .map(r -> r.path("edges"))
                        .orElse(mapper.createArrayNode());
        Set<String> linked = new LinkedHashSet<>();
        for (JsonNode edge : edges) {
            String from = edge.path("f").asText();
            String to = edge.path("t").asText();
            if (matched.contains(from) && !matched.contains(to)) {
                linked.add(to);
            } else if (matched.contains(to) && !matched.contains(from)) {
                linked.add(from);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("address", address);
        out.put("format", dev.sieve.core.crypto.CryptoAddresses.chain(address));
        out.put("listed", !matches.isEmpty());
        out.put("matches", matches.stream().map(e -> brief(snapshot, e)).toList());
        out.put("linkedTo", linked.stream().map(k -> node(snapshot, k)).toList());
        out.put(
                "note",
                matches.isEmpty()
                        ? "No published list carries this address. Only addresses that"
                                + " authorities publish are covered (US OFAC and Israel's NBCTF"
                                + " seizure orders); a wallet that is not listed can still have"
                                + " traded with listed wallets."
                        : "Exact match on a published address. linkedTo holds the people and"
                                + " companies the list itself names as holders; Sieve never infers"
                                + " who holds a wallet.");
        return out;
    }

    // ---- list_sources ----

    Map<String, Object> listSources(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        Optional<String> jurisdiction =
                args.text("jurisdiction").map(s -> s.toUpperCase(Locale.ROOT));
        Optional<String> search = args.text("search").map(s -> s.toLowerCase(Locale.ROOT));
        JsonNode file =
                snapshot.file("sources.json")
                        .orElseThrow(() -> new IOException("The data has no sources.json"));
        List<Map<String, Object>> rows = new ArrayList<>();
        int failing = 0;
        for (JsonNode s : file.path("sources")) {
            if (jurisdiction.isPresent()
                    && !jurisdiction.get().equals(s.path("jurisdiction").asText())) {
                continue;
            }
            if (search.isPresent()) {
                String text =
                        (s.path("source").asText()
                                        + " "
                                        + s.path("displayName").asText()
                                        + " "
                                        + s.path("authority").asText())
                                .toLowerCase(Locale.ROOT);
                if (!text.contains(search.get())) {
                    continue;
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("list", s.path("source").asText());
            row.put("name", s.path("displayName").asText());
            row.put("authority", s.path("authority").asText());
            row.put("jurisdiction", s.path("jurisdiction").asText());
            row.put("status", s.path("status").asText());
            if (s.hasNonNull("error")) {
                row.put("error", s.path("error").asText());
            }
            if (s.hasNonNull("lastFetched")) {
                row.put("lastFetched", s.path("lastFetched").asText());
            }
            row.put("records", s.path("entities").asInt());
            if (s.has("published")) {
                row.put("published", s.path("published").asInt());
            }
            if (s.has("byTopic")) {
                row.put("byTopic", s.path("byTopic"));
            }
            if (s.hasNonNull("homepage")) {
                row.put("homepage", s.path("homepage").asText());
            }
            if (s.has("reuse")) {
                row.put("reuse", s.path("reuse"));
            }
            if (!"LOADED".equals(s.path("status").asText())) {
                failing++;
            }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("lists", rows.size());
        out.put("notLoaded", failing);
        out.put("sources", rows);
        return out;
    }

    // ---- recent_changes ----

    Map<String, Object> recentChanges(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        Optional<LocalDate> since = args.text("since").map(SieveTools::date);
        Optional<String> list = args.text("list").map(s -> ListSource.fromString(s).name());
        Optional<String> key = args.text("key");
        int limit = args.integer("limitPerNight", 25, 1, 200);
        JsonNode file =
                snapshot.file("changes.json")
                        .orElseThrow(() -> new IOException("The data has no changes.json"));
        List<JsonNode> nights = new ArrayList<>();
        file.path("nights").forEach(nights::add);
        if (since.isEmpty() && nights.size() > 7) {
            nights = nights.subList(nights.size() - 7, nights.size());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode night : nights) {
            String date = night.path("date").asText();
            if (since.isPresent() && date.compareTo(since.get().toString()) < 0) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date);
            int total = 0;
            for (String kind : List.of("added", "removed", "changed")) {
                List<JsonNode> records = new ArrayList<>();
                for (JsonNode r : night.path("records").path(kind)) {
                    String k = r.path("k").asText();
                    if (list.isPresent() && !k.startsWith(list.get() + "/")) {
                        continue;
                    }
                    if (key.isPresent() && !k.equals(key.get())) {
                        continue;
                    }
                    records.add(r);
                }
                total += records.size();
                Map<String, Object> part = new LinkedHashMap<>();
                part.put("count", records.size());
                part.put("records", records.stream().limit(limit).toList());
                row.put(kind, part);
            }
            if (key.isPresent() && total == 0) {
                continue;
            }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        list.ifPresent(l -> out.put("list", l));
        key.ifPresent(k -> out.put("key", k));
        out.put("nights", rows);
        out.put(
                "note",
                "Records are keyed SOURCE/id; pass a key to get_entity for the full record. The log"
                        + " keeps the last 30 nights.");
        return out;
    }

    // ---- search_enforcement ----

    Map<String, Object> searchEnforcement(Map<String, Object> arguments) throws IOException {
        Args args = new Args(arguments);
        Snapshot snapshot = data.current();
        Optional<String> party = args.text("party").map(s -> s.toLowerCase(Locale.ROOT));
        Optional<String> authority = args.text("authority").map(s -> s.toUpperCase(Locale.ROOT));
        Optional<String> country = args.text("country").map(s -> s.toUpperCase(Locale.ROOT));
        Optional<LocalDate> since = args.text("since").map(SieveTools::date);
        boolean unverified = args.flag("includeUnverified", false);
        int limit = args.integer("limit", 20, 1, 100);

        JsonNode file =
                snapshot.file("enforcement.json")
                        .orElseThrow(() -> new IOException("The data has no enforcement.json"));
        List<JsonNode> actions = new ArrayList<>();
        for (JsonNode a : file.path("actions")) {
            if (party.isPresent()
                    && !(a.path("party").asText() + " " + a.path("summary").asText())
                            .toLowerCase(Locale.ROOT)
                            .contains(party.get())) {
                continue;
            }
            if (authority.isPresent() && !authority.get().equals(a.path("source").asText())) {
                continue;
            }
            if (country.isPresent() && !contains(a.path("targets"), country.get())) {
                continue;
            }
            if (since.isPresent()
                    && a.path("date").asText().compareTo(since.get().toString()) < 0) {
                continue;
            }
            actions.add(a);
        }
        actions.sort((x, y) -> y.path("date").asText().compareTo(x.path("date").asText()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", dataInfo(snapshot));
        out.put("actionsFound", actions.size());
        out.put("actions", actions.stream().limit(limit).toList());
        if (unverified) {
            List<JsonNode> reports = new ArrayList<>();
            snapshot.file("reports.json")
                    .ifPresent(
                            r ->
                                    r.path("reports")
                                            .forEach(
                                                    x -> {
                                                        if (matches(x, party, country)) {
                                                            reports.add(x);
                                                        }
                                                    }));
            List<JsonNode> news = new ArrayList<>();
            for (JsonNode n : file.path("suspected")) {
                boolean titleMatch =
                        party.isEmpty()
                                || n.path("title")
                                        .asText()
                                        .toLowerCase(Locale.ROOT)
                                        .contains(party.get());
                if (titleMatch
                        && (country.isEmpty() || contains(n.path("targets"), country.get()))) {
                    news.add(n);
                }
            }
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put(
                    "status",
                    "UNVERIFIED: user reports accepted after review and news of suspected breaches."
                            + " Not findings of any authority.");
            extra.put("userReports", reports.stream().limit(limit).toList());
            extra.put("news", news.stream().limit(limit).toList());
            out.put("unverified", extra);
        }
        out.put(
                "note",
                "Enforcement actions are published penalties and cases of OFAC, OFSI, HMRC, BIS,"
                        + " FinCEN and the DOJ as Sieve's nightly monitoring read them; follow the url for the"
                        + " authority's own text.");
        return out;
    }

    // ---- helpers ----

    private static boolean matches(
            JsonNode report, Optional<String> party, Optional<String> country) {
        if (party.isPresent()
                && !report.path("party").asText().toLowerCase(Locale.ROOT).contains(party.get())) {
            return false;
        }
        return country.isEmpty() || contains(report.path("targets"), country.get());
    }

    private static boolean contains(JsonNode array, String value) {
        for (JsonNode item : array) {
            if (value.equalsIgnoreCase(item.asText())) {
                return true;
            }
        }
        return false;
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(
                    "Dates must be written YYYY-MM-DD, got '" + text + "'");
        }
    }

    private static ScreeningRequest request(
            String name, Args args, double threshold, Optional<Set<ListSource>> sources) {
        Optional<EntityType> type = args.text("entityType").map(EntityType::fromString);
        ScreeningCriteria criteria =
                ScreeningCriteria.parse(
                        args.text("dateOfBirth").orElse(null),
                        args.text("placeOfBirth").orElse(null),
                        args.text("country").orElse(null),
                        args.text("address").orElse(null),
                        args.list("identifiers"),
                        args.text("gender").orElse(null));
        return new ScreeningRequest(name, type, sources, threshold, criteria);
    }

    private static Optional<Set<ListSource>> sources(List<String> lists) {
        if (lists.isEmpty()) {
            return Optional.empty();
        }
        Set<ListSource> set = EnumSet.noneOf(ListSource.class);
        for (String list : lists) {
            set.add(ListSource.fromString(list));
        }
        return Optional.of(set);
    }

    private static Map<String, Object> query(String name, Args args) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("name", name);
        for (String field :
                List.of(
                        "entityType",
                        "dateOfBirth",
                        "placeOfBirth",
                        "country",
                        "address",
                        "gender")) {
            args.text(field).ifPresent(v -> query.put(field, v));
        }
        List<String> ids = args.list("identifiers");
        if (!ids.isEmpty()) {
            query.put("identifiers", ids);
        }
        List<String> lists = args.list("lists");
        if (!lists.isEmpty()) {
            query.put("lists", lists);
        }
        return query;
    }

    private Map<String, Object> candidate(Snapshot snapshot, MatchResult result, boolean full) {
        String key = result.entity().id();
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("key", key);
        c.put("name", result.entity().primaryName().fullName());
        c.put("matchedName", matchedName(result));
        c.put("type", result.entity().entityType().name());
        c.put("list", result.entity().listSource().name());
        c.put("score", round(result.score()));
        c.put("nameScore", round(result.nameScore()));
        if (!result.evidence().isEmpty()) {
            List<Map<String, Object>> evidence = new ArrayList<>();
            for (FieldMatch f : result.evidence()) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("field", f.field());
                e.put("outcome", f.outcome().name());
                if (!f.recordValue().isEmpty()) {
                    e.put("recordValue", f.recordValue());
                }
                evidence.add(e);
            }
            c.put("evidence", evidence);
        }
        snapshot.entry(key)
                .ifPresent(
                        entry -> {
                            if (full) {
                                c.put("algorithm", result.matchAlgorithm());
                                c.put("countries", entry.countries());
                                c.put("programs", entry.programs());
                                c.put("topics", entry.topics());
                                if (!entry.birthDates().isEmpty()) {
                                    c.put("datesOfBirth", entry.birthDates());
                                }
                            }
                            List<String> elsewhere = snapshot.sameEntityElsewhere(entry);
                            if (!elsewhere.isEmpty()) {
                                c.put("alsoListedAs", elsewhere);
                            }
                            if (full) {
                                snapshot.pageUrl(entry).ifPresent(url -> c.put("pageUrl", url));
                            }
                        });
        return c;
    }

    /** The name the score was given for: the primary name or one of the aliases. */
    static String matchedName(MatchResult result) {
        String field = result.matchedField();
        if (field.startsWith("alias[") && field.endsWith("]")) {
            try {
                int i = Integer.parseInt(field.substring(6, field.length() - 1));
                if (i >= 0 && i < result.entity().aliases().size()) {
                    return result.entity().aliases().get(i).fullName();
                }
            } catch (NumberFormatException e) {
                // Falls through to the primary name
            }
        }
        return result.entity().primaryName().fullName();
    }

    private static Map<String, Object> brief(Snapshot snapshot, IndexEntry entry) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("key", entry.key());
        b.put("name", entry.name());
        b.put("type", entry.typeName());
        b.put("list", entry.source());
        b.put("countries", entry.countries());
        b.put("topics", entry.topics());
        snapshot.pageUrl(entry).ifPresent(url -> b.put("pageUrl", url));
        return b;
    }

    private static Map<String, Object> node(Snapshot snapshot, String key) {
        Optional<IndexEntry> entry = snapshot.entry(key);
        if (entry.isPresent()) {
            return brief(snapshot, entry.get());
        }
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("key", key);
        n.put("published", false);
        return n;
    }

    private static Map<String, Object> indexFacts(IndexEntry entry) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("aliases", entry.aliases());
        facts.put("countries", entry.countries());
        facts.put("programs", entry.programs());
        facts.put("topics", entry.topics());
        facts.put("datesOfBirth", entry.birthDates());
        facts.put("placesOfBirth", entry.birthPlaces());
        facts.put("identifiers", entry.identifiers());
        facts.put("addresses", entry.addresses());
        return facts;
    }

    private static IndexEntry entry(Snapshot snapshot, String key) {
        return snapshot.entry(key)
                .orElseThrow(
                        () ->
                                new IllegalArgumentException(
                                        "No published record has the key '"
                                                + key
                                                + "'. Keys look like OFAC_SDN/12345; take them"
                                                + " from screen_name results."));
    }

    private static Map<String, Object> dataInfo(Snapshot snapshot) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("generatedAt", snapshot.generatedAt());
        info.put("from", snapshot.location());
        info.put("records", snapshot.size());
        return info;
    }

    private static double round(double score) {
        return Math.round(score * 10000) / 10000.0;
    }
}
