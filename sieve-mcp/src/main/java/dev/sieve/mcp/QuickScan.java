package dev.sieve.mcp;

import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.match.algorithm.JaroWinkler;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A screening that needs no prepared index: every record's names are compared with the query by
 * Jaro-Winkler, in written order and with the words sorted, so "PUTIN, Vladimir" meets "Vladimir
 * Putin".
 *
 * <p>Used only while the full matching indexes are still being built after a start, so that the
 * first call answers instead of asking the caller to try again. It is slower per call and misses
 * what the full engines add: transliteration of other scripts, phonetic spellings and the weighing
 * of date of birth, country and identifiers.
 */
final class QuickScan {

    static final String ALGORITHM = "QUICK_SCAN";

    private QuickScan() {}

    /**
     * Screens a name against the records.
     *
     * @param request the screening request; its name, type, lists, topics and threshold are used
     * @param records every loaded record
     * @return candidates at or above the threshold, best first
     */
    static List<MatchResult> screen(
            ScreeningRequest request, Collection<SanctionedEntity> records) {
        String query = fold(request.name());
        if (query.isEmpty()) {
            return List.of();
        }
        String querySorted = sortWords(query);
        double threshold = request.threshold();
        List<MatchResult> results =
                new ArrayList<>(
                        records.parallelStream()
                                .filter(entity -> !skip(request, entity))
                                .map(entity -> match(entity, query, querySorted, threshold))
                                .filter(Objects::nonNull)
                                .toList());
        results.sort(null);
        return results;
    }

    private static MatchResult match(
            SanctionedEntity entity, String query, String querySorted, double threshold) {
        double best = score(query, querySorted, entity.primaryName(), threshold);
        String field = "primaryName";
        for (NameInfo alias : entity.aliases()) {
            double score = score(query, querySorted, alias, threshold);
            if (score > best) {
                best = score;
                field = "alias";
            }
        }
        return best >= threshold ? new MatchResult(entity, best, field, ALGORITHM) : null;
    }

    private static boolean skip(ScreeningRequest request, SanctionedEntity entity) {
        if (request.sources().isPresent()
                && !request.sources().get().contains(entity.listSource())) {
            return true;
        }
        if (!request.coversTopics(entity)) {
            return true;
        }
        if (request.entityType().isPresent()) {
            EntityType wanted = request.entityType().get();
            EntityType type = entity.entityType();
            boolean wantedPerson = wanted == EntityType.INDIVIDUAL;
            boolean isPerson = type == EntityType.INDIVIDUAL;
            if (wantedPerson != isPerson && !(wanted.isLegalEntity() && type.isLegalEntity())) {
                return true;
            }
        }
        return false;
    }

    private static double score(String query, String querySorted, NameInfo name, double threshold) {
        if (name == null) {
            return 0;
        }
        String folded = fold(name.fullName());
        if (folded.isEmpty()) {
            return 0;
        }
        double direct = JaroWinkler.similarityWithThreshold(query, folded, threshold);
        if (direct >= 0.999) {
            return 1.0;
        }
        double sorted =
                JaroWinkler.similarityWithThreshold(querySorted, sortWords(folded), threshold);
        return Math.min(1.0, Math.max(direct, sorted));
    }

    /** Lower case, accents removed, anything that is not a letter or digit turned into a space. */
    static String fold(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String decomposed = isAscii(text) ? text : Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(decomposed.length());
        boolean space = false;
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            if (Character.isLetterOrDigit(c)) {
                if (space && !out.isEmpty()) {
                    out.append(' ');
                }
                space = false;
                out.append(c);
            } else {
                space = true;
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean isAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7f) {
                return false;
            }
        }
        return true;
    }

    private static String sortWords(String folded) {
        String[] words = folded.split(" ");
        if (words.length < 2) {
            return folded;
        }
        Arrays.sort(words);
        return String.join(" ", words);
    }
}
