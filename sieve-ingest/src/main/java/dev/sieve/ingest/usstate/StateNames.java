package dev.sieve.ingest.usstate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads an organisation name as the State Department pages write it: a primary name, bracketed
 * acronyms or aliases, "a.k.a." and "f.k.a." alternatives and "formerly" names. A bracketed part
 * that is neither, such as "(Pakistan and Afghanistan offices — Kuwait office not designated)", is
 * kept as a note.
 *
 * @param primary the primary name
 * @param aliases the other names, in order
 * @param notes bracketed qualifiers that are not names
 */
record StateNames(String primary, List<String> aliases, List<String> notes) {

    private static final Pattern AKA =
            Pattern.compile(
                    "(?i)(?:^|[;,]\\s*|\\s+)(?:a\\.k\\.a\\.|f\\.k\\.a\\.|aka|formerly)\\s+");

    /**
     * Parses one entry.
     *
     * @param text the entry text
     * @return the names, or {@code null} for a blank entry
     */
    static StateNames parse(String text) {
        String t = text.replaceAll("\\s+", " ").strip();
        if (t.isEmpty()) {
            return null;
        }
        StringBuilder outside = new StringBuilder();
        List<String> groups = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch == '(') {
                if (depth > 0) {
                    current.append(ch);
                }
                depth++;
            } else if (ch == ')' && depth > 0) {
                depth--;
                if (depth == 0) {
                    groups.add(current.toString().strip());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            } else if (depth > 0) {
                current.append(ch);
            } else {
                outside.append(ch);
            }
        }
        Set<String> aliases = new LinkedHashSet<>();
        List<String> notes = new ArrayList<>();
        List<String> outsideNames = split(outside.toString());
        String primary = outsideNames.isEmpty() ? "" : outsideNames.get(0);
        aliases.addAll(outsideNames.subList(Math.min(1, outsideNames.size()), outsideNames.size()));
        for (String group : groups) {
            if (group.isEmpty()) {
                continue;
            }
            if (AKA.matcher(group).lookingAt() || startsWithAka(group)) {
                aliases.addAll(split(group));
            } else if (group.contains("—")
                    || group.toLowerCase(Locale.ROOT).contains("not designated")) {
                notes.add(group);
            } else {
                aliases.add(group);
            }
        }
        primary = primary.replaceAll("[\\s,;.]+$", "").strip();
        if (primary.isEmpty()) {
            return null;
        }
        aliases.remove(primary);
        aliases.removeIf(String::isBlank);
        return new StateNames(primary, List.copyOf(aliases), List.copyOf(notes));
    }

    private static boolean startsWithAka(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.startsWith("a.k.a.")
                || l.startsWith("f.k.a.")
                || l.startsWith("aka ")
                || l.startsWith("formerly ");
    }

    /** Splits text on its "a.k.a.", "f.k.a.", "aka" and "formerly" markers. */
    private static List<String> split(String s) {
        List<String> names = new ArrayList<>();
        for (String part : AKA.split(s)) {
            String p = part.replaceAll("^[\\s,;]+|[\\s,;]+$", "").strip();
            if (!p.isEmpty()) {
                names.add(p);
            }
        }
        return names;
    }
}
