package dev.sieve.ingest;

import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.ScriptType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits the name text of a development bank's debarment list into the name itself, the other names
 * written with it and the numbers in brackets. The banks write names such as {@code Alpha Co. Ltd.
 * (also known as Alpha) (formerly known as Beta Ltd.) (Reg. No. 123)} or {@code Doe, John (Mr.)},
 * with the other names after words such as {@code also known as}, {@code f/k/a} or {@code
 * formerly}, and short or native-script names in brackets.
 */
public final class DebarmentNames {

    /** Words that introduce another name, such as {@code also known as} or {@code f/k/a}. */
    private static final String MARKER =
            "(?:(?:currently|formerly|previously|now)\\s+)?(?:f/k/a|a/k/a|a\\.k\\.a\\.?|d/b/a|aka"
                    + "|formerly known as|formerl[yi](?:\\s+operating as)?|previously known as"
                    + "|also known as|also know as|now known as|known as|also spelled as"
                    + "|alternate spelling|(?:also\\s+)?doing business (?:as|under)|trading as"
                    + "|operating as|also)";

    /** A marker at the start of a bracketed note, such as {@code (formerly X)}. */
    private static final Pattern LEADING_MARKER =
            Pattern.compile("(?i)^" + MARKER + "(?![\\p{L}])\\s*[:\\-–]?\\s*");

    /** A marker inside the text, such as {@code X, f/k/a Y} or {@code X Also known as Y}. */
    private static final Pattern INLINE_MARKER =
            Pattern.compile(
                    "(?i)(?:\\s*[,;]\\s*|\\s+|(?<=\\)))"
                            + "(?:f/k/a|a/k/a|a\\.k\\.a\\.?|d/b/a|aka|formerly known as|formerly"
                            + "|previously known as|also known as|now known as|also spelled as"
                            + "|trading as|doing business as)"
                            + "(?![\\p{L}])\\s*[:\\-–]?\\s*");

    /** A label before a name, such as {@code in Russian:} or {@code Vietnamese name:}. */
    private static final Pattern LABEL =
            Pattern.compile(
                    "(?i)^[-–\\s]*(?:in\\s+\\p{L}+|\\p{L}+\\s+name|alternate spelling)\\s*:\\s*");

    /** A registration or tax number in brackets, such as {@code (Reg. No.: 123)}. */
    private static final Pattern NUMBER =
            Pattern.compile(
                    "(?i)^(TIN|Registration|Trade Register|Company|Reg\\.?)\\s*(?:No\\.?|Number)?"
                            + "\\s*[:.]?\\s*([A-Z0-9][A-Z0-9./ -]*[A-Z0-9])$");

    /** A title written before or after a name, such as {@code Mr.} or {@code (MS.)}. */
    private static final Pattern HONORIFIC =
            Pattern.compile("(?i)^(?:(?:MR|MRS|MS|MISS|DR|PROF)\\.?|(?:ENG|ENGR)\\.)$");

    private DebarmentNames() {}

    /**
     * The parts of one name text.
     *
     * @param primary the name itself, without other names, numbers or title; may be {@code null}
     *     when the text holds only other names
     * @param title a title such as {@code Mr.} written with the name; may be {@code null}
     * @param others the other names, in the order written
     * @param numbers registration and tax numbers written in brackets
     */
    public record Parsed(
            String primary,
            String title,
            List<String> others,
            List<Map.Entry<IdentifierType, String>> numbers) {

        /** Compact constructor copying the lists. */
        public Parsed {
            others = List.copyOf(Objects.requireNonNull(others, "others"));
            numbers = List.copyOf(Objects.requireNonNull(numbers, "numbers"));
        }
    }

    /**
     * Splits a name text into its parts.
     *
     * @param text the name text as published
     * @param individual whether the name is a person's; titles such as {@code Mr.} are then taken
     *     off
     * @param ignored tells which bracketed notes to drop, such as the town of a firm's branch
     * @return the parts
     */
    public static Parsed parse(String text, boolean individual, Predicate<String> ignored) {
        String rest = text.replaceAll("\\s+", " ").strip();
        int open = 0;
        for (char c : rest.toCharArray()) {
            open += c == '(' ? 1 : c == ')' ? -1 : 0;
        }
        if (open > 0) {
            rest = rest + ")".repeat(open);
        }
        rest = trimEnd(rest);
        String title = null;
        List<Map.Entry<IdentifierType, String>> numbers = new ArrayList<>();
        List<String> bracketed = new ArrayList<>();
        while (rest.endsWith(")")) {
            int start = matchingOpen(rest);
            if (start < 0) {
                break;
            }
            String note = unquote(rest.substring(start + 1, rest.length() - 1));
            rest = trimEnd(rest.substring(0, start));
            List<String> group = new ArrayList<>();
            Matcher number = NUMBER.matcher(note);
            Matcher marker = LEADING_MARKER.matcher(note);
            if (note.isEmpty() || ignored.test(note)) {
                continue;
            } else if (HONORIFIC.matcher(note).matches()) {
                title = note;
                continue;
            } else if (number.find()) {
                numbers.add(
                        0,
                        Map.entry(
                                number.group(1).equalsIgnoreCase("TIN")
                                        ? IdentifierType.TAX_ID
                                        : IdentifierType.REGISTRATION_NUMBER,
                                number.group(2).strip()));
                continue;
            } else if (marker.find()) {
                group.addAll(split(note.substring(marker.end())));
            } else if (note.startsWith("*") || Character.isLowerCase(note.charAt(0))) {
                // A note about the party, such as "(proprietor of X)"
                continue;
            } else if (individual) {
                for (String part : note.split(";")) {
                    addName(group, part);
                }
            } else {
                addName(group, note);
            }
            bracketed.addAll(0, group);
        }
        List<String> parts = new ArrayList<>(List.of(INLINE_MARKER.split(rest)));
        String primary =
                parts.isEmpty() ? null : clean(LABEL.matcher(parts.remove(0)).replaceFirst(""));
        Matcher leading = primary == null ? null : LEADING_MARKER.matcher(primary);
        if (leading != null && leading.lookingAt()) {
            // The whole text is another name, such as "Also known as X"
            parts.add(0, primary.substring(leading.end()));
            primary = null;
        }
        List<String> others = new ArrayList<>();
        for (String part : parts) {
            for (String name : split(part)) {
                addName(others, name);
            }
        }
        for (String other : bracketed) {
            addName(others, other);
        }
        if (individual) {
            String[] titled = takeTitle(primary);
            if (titled[0] != null) {
                title = titled[0];
            }
            primary = titled[1];
            others.replaceAll(name -> takeTitle(name)[1]);
        }
        if (primary != null && primary.isEmpty()) {
            primary = null;
        }
        List<String> distinct = new ArrayList<>();
        for (String other : others) {
            if (other != null
                    && !other.isEmpty()
                    && !other.equalsIgnoreCase(primary)
                    && distinct.stream().noneMatch(other::equalsIgnoreCase)) {
                distinct.add(other);
            }
        }
        return new Parsed(primary, title, distinct, numbers);
    }

    /**
     * Takes a title such as {@code Mr.} off the start or the end of a person's name, or off the
     * start of its given names after a comma ({@code Roth, Mr. Li}).
     *
     * @param name the name; may be {@code null}
     * @return the title (or {@code null}) and the name without it
     */
    public static String[] takeTitle(String name) {
        if (name == null) {
            return new String[] {null, null};
        }
        String title = null;
        List<String> kept = new ArrayList<>();
        String[] tokens = name.strip().split(" ");
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            boolean edge = i == 0 || i == tokens.length - 1 || tokens[i - 1].endsWith(",");
            if (edge && tokens.length > 1 && HONORIFIC.matcher(token).matches()) {
                title = title == null ? token : title;
            } else {
                kept.add(token);
            }
        }
        return new String[] {title, String.join(" ", kept).replaceAll("[,;]$", "").strip()};
    }

    /**
     * Builds an alias. A one-word Latin name (a surname or an acronym) is weak; a longer or
     * native-script one is strong.
     *
     * @param name the alias
     * @return the alias as a name record
     */
    public static NameInfo alias(String name) {
        ScriptType script = script(name);
        NameStrength strength =
                script == ScriptType.LATIN && !name.contains(" ")
                        ? NameStrength.WEAK
                        : NameStrength.STRONG;
        return new NameInfo(name, null, null, null, null, NameType.AKA, strength, script);
    }

    /**
     * Guesses the script a name is written in from its letters.
     *
     * @param name the name
     * @return the script; {@link ScriptType#LATIN} when every letter is Latin
     */
    public static ScriptType script(String name) {
        ScriptType found = ScriptType.LATIN;
        for (int i = 0; i < name.length(); ) {
            int c = name.codePointAt(i);
            i += Character.charCount(c);
            if (!Character.isLetter(c) || c < 0x250) {
                continue;
            }
            Character.UnicodeScript s = Character.UnicodeScript.of(c);
            switch (s) {
                case HAN, HIRAGANA, KATAKANA, HANGUL -> {
                    return ScriptType.CJK;
                }
                case CYRILLIC -> {
                    return ScriptType.CYRILLIC;
                }
                case ARABIC -> {
                    return ScriptType.ARABIC;
                }
                case LATIN -> {}
                default -> found = ScriptType.OTHER;
            }
        }
        return found;
    }

    /** Splits a run of other names on {@code ;}, {@code or} and inner markers. */
    private static List<String> split(String text) {
        List<String> names = new ArrayList<>();
        String rest = text.strip();
        // A nested bracket such as "X (in Tajik: Y)" holds one more name
        while (rest.endsWith(")")) {
            int start = matchingOpen(rest);
            if (start <= 0) {
                break;
            }
            String inner = rest.substring(start + 1, rest.length() - 1);
            rest = trimEnd(rest.substring(0, start));
            names.addAll(0, split(inner));
        }
        List<String> head = new ArrayList<>();
        for (String piece : INLINE_MARKER.split(LABEL.matcher(rest).replaceFirst(""))) {
            for (String part : piece.split("(?i)\\s*;\\s*|\\s+or\\s+")) {
                String name = clean(LABEL.matcher(part).replaceFirst(""));
                if (!name.isEmpty()) {
                    head.add(name);
                }
            }
        }
        names.addAll(0, head);
        return names;
    }

    private static String clean(String text) {
        return trimEnd(unquote(text.strip()));
    }

    private static String trimEnd(String text) {
        return text.replaceAll("[\\s,;]+$", "").strip();
    }

    private static int matchingOpen(String text) {
        int depth = 0;
        for (int i = text.length() - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static String unquote(String text) {
        return text.strip()
                .replaceAll("^[\"'\u201c\u2018\u00ab]+|[\"'\u201d\u2019\u00bb]+$", "")
                .strip();
    }

    private static void addName(List<String> names, String name) {
        String clean = clean(name);
        if (!clean.isEmpty() && !names.contains(clean)) {
            names.add(clean);
        }
    }
}
