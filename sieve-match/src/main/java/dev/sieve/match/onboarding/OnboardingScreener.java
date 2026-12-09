package dev.sieve.match.onboarding;

import dev.sieve.core.crypto.WalletLookup;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.FieldMatch;
import dev.sieve.core.match.FieldMatch.Outcome;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningCriteria;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.SanctionedEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Screens a whole customer at onboarding: the customer and every related party by name, with date
 * of birth, country, identifiers, address and gender weighed in, plus an exact search on their
 * identifiers, and every wallet address by exact match. Each hit says why it counts; the verdict is
 * {@link Verdict#MATCH} only when a fact beyond the name agrees (an identifier, or a near-exact
 * name with its date of birth or, for a company, its country), or a wallet is listed. The
 * dashboard's onboarding page applies the same rules in the browser.
 */
public final class OnboardingScreener {

    /** Owners on lists holding this share or more together make the company a match. */
    static final double BLOCKING_OWNERSHIP = 50.0;

    private final MatchEngine engine;

    /**
     * Creates a screener.
     *
     * @param engine the match engine names are screened with
     */
    public OnboardingScreener(MatchEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine must not be null");
    }

    /**
     * Screens a profile.
     *
     * @param profile the customer, its related parties and wallets
     * @param index the records to screen against
     * @param threshold the least score that counts as a hit
     * @param maxHits the most hits kept per party
     * @return the result
     * @throws IllegalArgumentException if a date of birth or gender cannot be read
     */
    public OnboardingResult screen(
            OnboardingProfile profile, EntityIndex index, double threshold, int maxHits) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(index, "index must not be null");
        List<PartyResult> parties = new ArrayList<>();
        Stream.concat(Stream.of(profile.customer()), profile.relatedParties().stream())
                .filter(p -> !p.name().isBlank())
                .forEach(p -> parties.add(screenParty(p, index, threshold, maxHits)));
        for (String wallet : profile.wallets()) {
            parties.add(screenWallet(wallet, index));
        }

        List<String> reasons = new ArrayList<>();
        Verdict verdict = Verdict.CLEAR;
        for (PartyResult r : parties) {
            verdict = verdict.worst(r.verdict());
            List<OnboardingHit> strong = r.hits().stream().filter(OnboardingHit::strong).toList();
            if (!strong.isEmpty()) {
                OnboardingHit h = strong.get(0);
                reasons.add(
                        r.label()
                                + ": "
                                + h.reason()
                                + " on "
                                + h.entity().listSource().displayName()
                                + (strong.size() > 1
                                        ? " and " + (strong.size() - 1) + " more"
                                        : ""));
            } else if (!r.hits().isEmpty()) {
                int n = r.hits().size();
                reasons.add(
                        r.label()
                                + ": "
                                + n
                                + " possible match"
                                + (n == 1 ? "" : "es")
                                + " to review");
            }
        }
        double listedOwnership =
                parties.stream()
                        .filter(r -> r.verdict() == Verdict.MATCH)
                        .flatMap(r -> r.party().stream())
                        .filter(p -> p.role().equals("owner"))
                        .mapToDouble(p -> p.ownership().orElse(0.0))
                        .sum();
        if (profile.customer().company() && listedOwnership >= BLOCKING_OWNERSHIP) {
            verdict = Verdict.MATCH;
            reasons.add(
                    String.format(
                            Locale.ROOT,
                            "Owners found on lists hold %.0f%% of the company together: it may be"
                                    + " blocked under ownership rules such as OFAC's 50%% rule",
                            listedOwnership));
        }
        if (reasons.isEmpty()) {
            reasons.add("No party or wallet is on any list screened");
        }
        return new OnboardingResult(verdict, reasons, parties, threshold);
    }

    private PartyResult screenParty(
            OnboardingParty p, EntityIndex index, double threshold, int maxHits) {
        ScreeningCriteria criteria =
                ScreeningCriteria.parse(
                        p.dateOfBirth().orElse(null),
                        null,
                        p.country().orElse(null),
                        p.address().orElse(null),
                        p.identifiers(),
                        p.company() ? null : p.gender().orElse(null));
        Optional<EntityType> type =
                p.company() ? Optional.empty() : Optional.of(EntityType.INDIVIDUAL);

        Map<String, MatchResult> best = new LinkedHashMap<>();
        for (String name : Stream.concat(Stream.of(p.name()), p.aliases().stream()).toList()) {
            if (name.isBlank()) {
                continue;
            }
            ScreeningRequest request =
                    new ScreeningRequest(name, type, Optional.empty(), threshold, criteria);
            for (MatchResult r : engine.screen(request, index)) {
                EntityType t = r.entity().entityType();
                if (p.company() && (t == EntityType.INDIVIDUAL || t == EntityType.CRYPTO_WALLET)) {
                    continue;
                }
                best.merge(r.entity().id(), r, (a, b) -> b.score() > a.score() ? b : a);
            }
        }

        List<OnboardingHit> hits = new ArrayList<>();
        best.values().stream()
                .sorted(Comparator.comparingDouble(MatchResult::score).reversed())
                .forEach(r -> hits.add(classify(r, p)));
        // An identifier alone finds a record whatever the name says
        Set<String> wanted =
                p.identifiers().stream()
                        .map(OnboardingScreener::identifierKey)
                        .filter(s -> !s.isEmpty())
                        .collect(Collectors.toSet());
        if (!wanted.isEmpty()) {
            for (SanctionedEntity e : index.all()) {
                if (best.containsKey(e.id())) {
                    continue;
                }
                Optional<Identifier> id =
                        e.identifiers().stream()
                                .filter(i -> wanted.contains(identifierKey(i.value())))
                                .findFirst();
                id.ifPresent(
                        i ->
                                hits.add(
                                        0,
                                        new OnboardingHit(
                                                e,
                                                1.0,
                                                0.0,
                                                List.of(
                                                        new FieldMatch(
                                                                "identifier",
                                                                Outcome.MATCH,
                                                                i.type().displayName()
                                                                        + " "
                                                                        + i.value())),
                                                true,
                                                "An ID number you gave is on the record")));
            }
        }
        List<OnboardingHit> kept = hits.stream().limit(maxHits).toList();

        List<String> notes = new ArrayList<>();
        if (!p.company() && p.dateOfBirth().isEmpty()) {
            notes.add(
                    "No date of birth given, so name matches cannot be told apart from namesakes");
        }
        if (p.country().isEmpty()) {
            notes.add("No country given");
        }
        Verdict verdict =
                kept.stream().anyMatch(OnboardingHit::strong)
                        ? Verdict.MATCH
                        : kept.isEmpty() ? Verdict.CLEAR : Verdict.REVIEW;
        return new PartyResult(Optional.of(p), Optional.empty(), kept, verdict, notes);
    }

    /** Why a name hit matters, and whether the facts make it a match rather than one to review. */
    static OnboardingHit classify(MatchResult r, OnboardingParty p) {
        Map<String, Outcome> ev =
                r.evidence().stream()
                        .collect(
                                Collectors.toMap(
                                        FieldMatch::field,
                                        FieldMatch::outcome,
                                        (a, b) -> a,
                                        LinkedHashMap::new));
        double name = r.nameScore();
        boolean strong;
        String reason;
        if (ev.get("identifier") == Outcome.MATCH) {
            strong = true;
            reason = "An ID number you gave is on the record";
        } else if (!p.company() && name >= 0.95 && ev.get("dateOfBirth") == Outcome.MATCH) {
            strong = true;
            reason = "Name and date of birth agree with the record";
        } else if (p.company() && name >= 0.97 && ev.get("country") == Outcome.MATCH) {
            strong = true;
            reason = "Company name and country agree with the record";
        } else {
            strong = false;
            List<String> parts = new ArrayList<>();
            parts.add(
                    String.format(
                            Locale.ROOT,
                            "Name %s (%.2f)",
                            name >= 0.97 ? "matches" : "is similar",
                            name));
            List<String> agree = fields(ev, Outcome.MATCH, Outcome.PARTIAL);
            List<String> differ = fields(ev, Outcome.MISMATCH);
            List<String> absent = fields(ev, Outcome.NOT_ON_RECORD);
            if (!agree.isEmpty()) {
                parts.add(String.join(", ", agree) + (agree.size() == 1 ? " agrees" : " agree"));
            }
            if (!differ.isEmpty()) {
                parts.add(
                        String.join(", ", differ) + (differ.size() == 1 ? " differs" : " differ"));
            }
            if (!absent.isEmpty()) {
                parts.add("the list does not state " + String.join(", ", absent));
            }
            reason = String.join("; ", parts);
        }
        return new OnboardingHit(r.entity(), r.score(), name, r.evidence(), strong, reason);
    }

    private static final Map<String, String> FIELD_WORDS =
            Map.of(
                    "dateOfBirth", "date of birth",
                    "identifier", "ID number",
                    "country", "country",
                    "placeOfBirth", "place of birth",
                    "address", "address",
                    "gender", "gender");

    private static List<String> fields(Map<String, Outcome> ev, Outcome... outcomes) {
        List<Outcome> wanted = List.of(outcomes);
        return ev.entrySet().stream()
                .filter(e -> wanted.contains(e.getValue()))
                .map(e -> FIELD_WORDS.getOrDefault(e.getKey(), e.getKey()))
                .toList();
    }

    private static PartyResult screenWallet(String address, EntityIndex index) {
        WalletLookup.Result r =
                WalletLookup.screen(address, index.all(), Optional.empty(), index::findById);
        List<OnboardingHit> hits = new ArrayList<>();
        for (SanctionedEntity e : r.matches()) {
            hits.add(
                    new OnboardingHit(
                            e,
                            1.0,
                            1.0,
                            List.of(),
                            true,
                            e.entityType() == EntityType.CRYPTO_WALLET
                                    ? "The address is on the list"
                                    : "The address is an identifier of this record"));
        }
        for (SanctionedEntity holder : r.holders()) {
            hits.add(
                    new OnboardingHit(
                            holder,
                            1.0,
                            1.0,
                            List.of(),
                            true,
                            "Holder the list names for the wallet"));
        }
        return new PartyResult(
                Optional.empty(),
                Optional.of(address),
                hits,
                hits.isEmpty() ? Verdict.CLEAR : Verdict.MATCH,
                List.of());
    }

    /** An identifier with case, spaces and punctuation removed, as the dashboard compares them. */
    static String identifierKey(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
