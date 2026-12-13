package dev.sieve.match;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.match.algorithm.DoubleMetaphone;
import dev.sieve.match.algorithm.JaroWinkler;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Match engine that uses Double Metaphone phonetic encoding for name matching.
 *
 * <p>Catches transliteration variants that fuzzy string matching may miss, such as:
 *
 * <ul>
 *   <li>"Muammar Gaddafi" vs "Moammar Qadhafi"
 *   <li>"Osama" vs "Usama"
 *   <li>"Chechen" vs "Chechen"
 * </ul>
 *
 * <p>Compares phonetic codes of the query against phonetic codes of each entity's names. A name
 * matches when every query word sounds like a word of the name. Sounding alike says little about
 * how close two spellings are (Double Metaphone codes "Hussain", "Hassan" and "Hosni" alike), so a
 * match is graded by the spelling of the matched words: their mean Jaro-Winkler similarity maps
 * onto a score between {@link #MIN_SCORE} and {@link #MAX_SCORE}. A close spelling scores near the
 * top and a loose one near the bottom; a phonetic match alone never reaches the 0.95 band, which is
 * left to the spelling-based engines. Matches that cover only part of a name, such as a lone first
 * name, are discounted by {@link PartialNameMatch} and dropped when they fall below the request
 * threshold.
 *
 * <p>This engine is designed to be used alongside {@link FuzzyMatchEngine} inside a {@link
 * CompositeMatchEngine}, where the highest score per entity wins.
 */
public final class PhoneticMatchEngine implements MatchEngine {

    private static final Logger log = LoggerFactory.getLogger(PhoneticMatchEngine.class);
    private static final String ALGORITHM_NAME = "DOUBLE_METAPHONE";

    /** Score of a full-name phonetic match whose matched words are spelled very differently. */
    static final double MIN_SCORE = 0.80;

    /** Score of a full-name phonetic match whose matched words are spelled the same. */
    static final double MAX_SCORE = 0.92;

    /**
     * Mean word similarity at or below which a match gets {@link #MIN_SCORE}. Words with the same
     * code rarely fall lower; between this and 1.0 the score rises linearly.
     */
    static final double SIMILARITY_FLOOR = 0.5;

    private final NormalizedNameCache nameCache;
    private final NgramIndex ngramIndex;
    private final PhoneticIndex phoneticIndex = new PhoneticIndex();

    /** Creates a phonetic match engine with shared name cache and n-gram index. */
    public PhoneticMatchEngine(NormalizedNameCache nameCache, NgramIndex ngramIndex) {
        this.nameCache = nameCache;
        this.ngramIndex = ngramIndex;
    }

    /** Creates a phonetic match engine with a shared name cache (no n-gram filtering). */
    public PhoneticMatchEngine(NormalizedNameCache nameCache) {
        this(nameCache, new NgramIndex());
    }

    /** Creates a phonetic match engine with its own name cache and n-gram index. */
    public PhoneticMatchEngine() {
        this(new NormalizedNameCache());
    }

    @Override
    public List<MatchResult> screen(ScreeningRequest request, EntityIndex index) {
        nameCache.ensureBuilt(index);
        // The phonetic index reads only the name cache, so it is built first: a caller warming the
        // n-gram index on another thread then builds both at once
        phoneticIndex.ensureBuilt(index, nameCache);
        ngramIndex.ensureBuilt(index, nameCache);

        String normalizedQuery =
                NameNormalizer.normalizeQuery(request.name(), request.entityType());
        DoubleMetaphone.PhoneticCode[] queryCodes = PhoneticIndex.encode(normalizedQuery);
        String[] queryWords = normalizedQuery.split("\\s+");
        int queryTokenCount = PartialNameMatch.tokenCount(normalizedQuery);

        // Trigrams do not follow sound, so candidates come from the phonetic codes themselves
        List<PhoneticIndex.Entry> candidates = phoneticIndex.candidates(queryCodes);
        List<MatchResult> results = new ArrayList<>();

        for (PhoneticIndex.Entry candidate : candidates) {
            SanctionedEntity entity = candidate.entity();
            if (request.sources().isPresent()
                    && !request.sources().get().contains(entity.listSource())) {
                continue;
            }
            if (RecordTypes.excludes(request, nameCache.get(entity))) {
                continue;
            }

            MatchResult result =
                    findPhoneticMatch(candidate, queryCodes, queryWords, queryTokenCount);
            if (result != null && result.score() >= request.threshold()) {
                results.add(result);
            }
        }

        results.sort(null);
        log.debug(
                "Phonetic match screening [query={}, candidates={}, matches={}]",
                request.name(),
                candidates.size(),
                results.size());
        return results;
    }

    /**
     * Maps the mean Jaro-Winkler similarity of the matched words onto the phonetic score range.
     *
     * @param similarity mean similarity of the matched words, 0 to 1
     * @return a score between {@link #MIN_SCORE} and {@link #MAX_SCORE}
     */
    static double grade(double similarity) {
        double t = (similarity - SIMILARITY_FLOOR) / (1.0 - SIMILARITY_FLOOR);
        t = Math.max(0.0, Math.min(1.0, t));
        return MIN_SCORE + (MAX_SCORE - MIN_SCORE) * t;
    }

    /**
     * Finds the best phonetic match between the query and the entity's names.
     *
     * <p>A full-name match is graded by {@link #grade}; a match that covers only part of a name (a
     * single name component, or a single-token query against a longer name) is then discounted by
     * {@link PartialNameMatch}.
     *
     * @return the best match, or {@code null} if no name matches
     */
    private MatchResult findPhoneticMatch(
            PhoneticIndex.Entry candidate,
            DoubleMetaphone.PhoneticCode[] queryCodes,
            String[] queryWords,
            int queryTokenCount) {
        NormalizedNameCache.NormalizedEntry cached = nameCache.get(candidate.entity());
        double bestScore = 0.0;
        String bestField = null;

        DoubleMetaphone.PhoneticCode[][] fullNames = candidate.fullNames();
        for (int i = 0; i < fullNames.length && bestScore < MAX_SCORE; i++) {
            String name = i == 0 ? cached.primaryName() : cached.aliases().get(i - 1);
            double similarity = wordSimilarity(fullNames[i], queryCodes, name, queryWords);
            if (similarity < 0) {
                continue;
            }
            double score = grade(similarity);
            if (PartialNameMatch.isLoneToken(queryTokenCount, name)) {
                score = PartialNameMatch.discount(score);
            }
            if (score > bestScore) {
                bestScore = score;
                bestField = i == 0 ? "primaryName" : "alias[" + (i - 1) + "]";
            }
        }

        DoubleMetaphone.PhoneticCode[][] components = candidate.components();
        List<String> componentNames = cached.nameComponents();
        double partialCeiling = PartialNameMatch.discount(MAX_SCORE);
        for (int i = 0; i < components.length && bestScore < partialCeiling; i++) {
            double similarity =
                    wordSimilarity(components[i], queryCodes, componentNames.get(i), queryWords);
            if (similarity < 0) {
                continue;
            }
            double score = PartialNameMatch.discount(grade(similarity));
            if (score > bestScore) {
                bestScore = score;
                bestField = "nameComponent[" + i + "]";
            }
        }

        return bestField == null
                ? null
                : new MatchResult(candidate.entity(), bestScore, bestField, ALGORITHM_NAME);
    }

    /**
     * Mean spelling similarity of the query words to the name words they sound like, or -1 when the
     * name does not match.
     *
     * <p>A match requires that every query word sounds like a distinct word of the name. Each query
     * word is paired with the most similarly spelled unused name word that shares its code, and the
     * Jaro-Winkler similarities of the pairs are averaged.
     */
    static double wordSimilarity(
            DoubleMetaphone.PhoneticCode[] candidateCodes,
            DoubleMetaphone.PhoneticCode[] queryCodes,
            String candidateName,
            String[] queryWords) {
        if (!matchesTokens(candidateCodes, queryCodes)) {
            return -1;
        }
        String[] words = candidateName.split("\\s+");
        if (words.length != candidateCodes.length) {
            // Codes and words come from the same split; a mismatch would be a bug, not a match
            return -1;
        }
        boolean[] used = new boolean[words.length];
        double total = 0.0;
        for (int q = 0; q < queryCodes.length; q++) {
            int best = -1;
            double bestSimilarity = -1.0;
            for (int j = 0; j < words.length; j++) {
                if (!used[j] && codesMatch(queryCodes[q], candidateCodes[j])) {
                    double similarity = JaroWinkler.similarity(queryWords[q], words[j]);
                    if (similarity > bestSimilarity) {
                        bestSimilarity = similarity;
                        best = j;
                    }
                }
            }
            if (best < 0) {
                // The greedy pairing found a match that the best-spelling pairing cannot repeat
                return -1;
            }
            if (queryCodes.length > 1) {
                used[best] = true;
            }
            total += bestSimilarity;
        }
        return total / queryCodes.length;
    }

    /**
     * Checks if the phonetic codes of the candidate's tokens match the query codes.
     *
     * <p>A match requires that every query token has a phonetic match in the candidate tokens. This
     * handles multi-word names where each word must phonetically match some word in the candidate.
     */
    private static boolean matchesTokens(
            DoubleMetaphone.PhoneticCode[] candidateCodes,
            DoubleMetaphone.PhoneticCode[] queryCodes) {
        if (queryCodes.length == 0 || candidateCodes.length == 0) {
            return false;
        }

        // Single-token query: match against any candidate token
        if (queryCodes.length == 1) {
            for (DoubleMetaphone.PhoneticCode cc : candidateCodes) {
                if (codesMatch(queryCodes[0], cc)) {
                    return true;
                }
            }
            return false;
        }

        // Multi-token query: each query token must match some candidate token
        int matched = 0;
        boolean[] used = new boolean[candidateCodes.length];
        for (DoubleMetaphone.PhoneticCode queryCode : queryCodes) {
            for (int j = 0; j < candidateCodes.length; j++) {
                if (!used[j] && codesMatch(queryCode, candidateCodes[j])) {
                    used[j] = true;
                    matched++;
                    break;
                }
            }
        }
        return matched == queryCodes.length;
    }

    private static boolean codesMatch(
            DoubleMetaphone.PhoneticCode a, DoubleMetaphone.PhoneticCode b) {
        if (a.primary().isEmpty() || b.primary().isEmpty()) {
            return false;
        }
        return a.primary().equals(b.primary())
                || a.primary().equals(b.alternate())
                || a.alternate().equals(b.primary())
                || a.alternate().equals(b.alternate());
    }
}
