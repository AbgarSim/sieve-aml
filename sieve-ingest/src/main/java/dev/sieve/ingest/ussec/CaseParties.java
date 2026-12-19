package dev.sieve.ingest.ussec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits an SEC case caption such as "AIC, Inc., Community Bankers Securities, LLC, Nicholas D.
 * Skaltsounis, John B. Guyette and John R. Graves" into its parties.
 *
 * <p>Captions separate parties with commas, semicolons and a final "and", but company names carry
 * commas and periods of their own ("Apollo Management V, L.P.", "Bank of America, N.A.", "Merrill
 * Lynch, Pierce, Fenner &amp; Smith, Inc."). A comma part that starts with a company or name suffix
 * (Inc., LLC, L.P., N.A., Jr., CPA) is joined to the party before it; single words before a part
 * with "&amp;" belong to that firm name; and a caption of two single words ("Burleson, James") is a
 * person written surname first. "f/k/a", "fka", "a/k/a", "d/b/a" and "now known as" names,
 * bracketed or not, become aliases of the party they follow; other bracketed text and "et al." are
 * dropped.
 *
 * @param name the party's name
 * @param aliases its other names
 */
record CaseParties(String name, List<String> aliases) {

    private static final Set<String> SUFFIXES =
            Set.of(
                    "inc", "inc.", "llc", "l.l.c.", "lp", "l.p.", "llp", "lllp", "l.l.p.", "ltd",
                    "ltd.", "limited", "corp", "corp.", "co", "co.", "company", "n.a.", "na", "plc",
                    "p.l.c.", "ag", "s.a.", "sa", "n.v.", "nv", "b.v.", "gmbh", "pte", "pte.", "jr",
                    "jr.", "sr", "sr.", "ii", "iii", "iv", "s.c.", "cpa", "c.p.", "esq", "esq.");
    private static final Set<String> DROPPED_SUFFIXES = Set.of("cpa", "c.p.", "esq", "esq.");
    private static final Pattern ALIAS_MARK =
            Pattern.compile(
                    "(?i)^(?:f/k/a|fka|f\\.k\\.a\\.|a/k/a|aka|a\\.k\\.a\\.|d/b/a|dba|formerly(?: known as)?|now known as|now named)\\s+");
    private static final Pattern INLINE_ALIAS =
            Pattern.compile(
                    "(?i)\\s+(f/k/a|fka|f\\.k\\.a\\.|a/k/a|a\\.k\\.a\\.|d/b/a|now known as|now named)\\s+");
    private static final Pattern NO_SPLIT_AFTER_AND =
            Pattern.compile("(?i)^(?:gas|company|co\\.?|sons|associates|development)\\b");
    private static final Pattern ORGANISATION =
            Pattern.compile(
                    "(?i)\\b(?:inc|llc|l\\.l\\.c|lp|l\\.p|llp|ltd|limited|corp|corporation|company|co"
                            + "|bank|bancorp|n\\.a|plc|ag|s\\.a|n\\.v|group|holdings?|partners|fund|funds"
                            + "|trust|capital|management|managers|securities|advisors|advisers|associates"
                            + "|investments?|investors|financial|services|markets|energy|technologies"
                            + "|technology|industries|international|pharmaceuticals|consultants|solutions"
                            + "|systems|resources|realty|properties|global|asset|wealth|trading|traders|power"
                            + "|electric|oncology|foods|mineral|water|motors?|health|healthcare|insurance"
                            + "|software|computer|mortgage|exchange|ventures|equity|media|petroleum|oil|gas"
                            + "|mining|airlines|network|networks|enterprises|software|chrysler|facebook"
                            + "|delphi|ameritrust|kpmg|barclays|citigroup|bp)\\b|&|\\d|, na$");
    private static final Pattern PERSON =
            Pattern.compile("[A-Z][\\p{L}'.-]*(?: [A-Z][\\p{L}'.-]*){1,4}");
    private static final Pattern NICKNAME_AKA =
            Pattern.compile("(\\p{L}+) (?:aka|a/k/a) [“\"]([^”\"]+)[”\"] (\\p{L}+)");
    private static final Pattern CASE_NAME = Pattern.compile("^SEC\\b.*?\\bv\\.\\s+(.+)$");
    private static final char COMMA = '\u0001';
    private static final char SEMICOLON = '\u0002';

    /**
     * Returns the parties a caption names.
     *
     * @param caption the case caption
     * @return the parties in caption order, without blanks
     */
    static List<CaseParties> split(String caption) {
        String text = normalise(caption);
        text = protectBrackets(text);
        List<Builder> parties = new ArrayList<>();
        String[] chunks = text.split(";");
        for (String chunk : chunks) {
            String c = chunk.strip().replaceFirst("(?i)^and\\s+", "");
            if (!c.isEmpty()) {
                splitChunk(c, parties);
            }
        }
        List<CaseParties> result = new ArrayList<>();
        for (Builder b : parties) {
            String name = clean(b.name.toString()).replaceFirst("^the\\s+", "");
            Matcher caseName = CASE_NAME.matcher(name);
            if (caseName.matches()) {
                name = caseName.group(1).strip();
            }
            if (name.isEmpty()) {
                continue;
            }
            List<String> aliases = new ArrayList<>();
            for (StringBuilder a : b.aliases) {
                String alias = clean(a.toString());
                if (!alias.isEmpty() && !alias.equals(name) && !aliases.contains(alias)) {
                    aliases.add(alias);
                }
            }
            result.add(new CaseParties(name, List.copyOf(aliases)));
        }
        return result;
    }

    private static String normalise(String caption) {
        String t = caption.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        t = t.replaceFirst("^[-–]\\s*", "");
        t = t.replaceFirst("(?i)^In the Matter of\\s+", "");
        t = t.replaceAll("(?i),?\\s*\\bet al\\.?", "");
        t = t.replaceAll("\\s*\\(\\d[\\d-]*\\)\\s*$", "");
        t = NICKNAME_AKA.matcher(t).replaceAll("$1 $3 a/k/a $2 $3");
        t = t.replaceAll("\\s*[“\"][^”\"]+[”\"]\\s*", " ");
        t = t.replaceAll("\\s+\\.", ".");
        return t.strip();
    }

    /**
     * Turns bracketed alias names into inline "f/k/a" names with their commas protected, and drops
     * other bracketed text.
     */
    private static String protectBrackets(String text) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (ch == '(') {
                int end = text.indexOf(')', i);
                if (end < 0) {
                    break;
                }
                String inside = text.substring(i + 1, end).strip();
                Matcher mark = ALIAS_MARK.matcher(inside);
                if (mark.find()) {
                    out.append(" f/k/a ")
                            .append(protect(inside.substring(mark.end()).strip()))
                            .append(' ');
                }
                i = end + 1;
            } else {
                out.append(ch);
                i++;
            }
        }
        return out.toString().replaceAll("\\s+", " ").replaceAll("\\s+,", ",").strip();
    }

    private static String protect(String s) {
        return s.replace(',', COMMA).replace(';', SEMICOLON);
    }

    private static void splitChunk(String chunk, List<Builder> parties) {
        List<String> parts = new ArrayList<>();
        for (String p : chunk.split(",")) {
            if (!p.isBlank()) {
                parts.add(p.strip());
            }
        }
        while (parts.size() > 2
                && DROPPED_SUFFIXES.contains(
                        parts.get(parts.size() - 1).toLowerCase(Locale.ROOT))) {
            parts.remove(parts.size() - 1);
        }
        if (parts.size() == 2 && isSingleWord(parts.get(0)) && isSingleWord(parts.get(1))) {
            Builder person = new Builder();
            person.name.append(parts.get(1)).append(' ').append(parts.get(0));
            parties.add(person);
            return;
        }
        if (parts.size() == 2
                && isSingleWord(parts.get(0))
                && looksLikeOrganisation(parts.get(1))
                && leadingSuffix(parts.get(1)) == null) {
            // "Train, Babcock Advisors LLC" is one firm
            Builder firm = new Builder();
            firm.name.append(parts.get(0)).append(", ").append(parts.get(1));
            parties.add(firm);
            splitLastAnd(parties, parties.size() - 1);
            return;
        }
        parts = joinFirmNames(parts);
        int firstNew = parties.size();
        StringBuilder target = null;
        for (String part : parts) {
            String p = part;
            String suffix = leadingSuffix(p);
            if (suffix != null && target != null) {
                if (!DROPPED_SUFFIXES.contains(suffix.toLowerCase(Locale.ROOT))) {
                    target.append(", ").append(suffix);
                }
                p = p.substring(suffix.length()).strip();
                if (p.isEmpty()) {
                    continue;
                }
            }
            Matcher alias = ALIAS_MARK.matcher(p);
            if (alias.find() && target != null && !parties.isEmpty()) {
                StringBuilder a = new StringBuilder(p.substring(alias.end()).strip());
                parties.get(parties.size() - 1).aliases.add(a);
                target = a;
                continue;
            }
            p = p.replaceFirst("(?i)^and\\s+", "");
            Builder b = new Builder();
            Matcher inline = INLINE_ALIAS.matcher(p);
            if (inline.find()) {
                b.name.append(p, 0, inline.start());
                StringBuilder a = new StringBuilder(p.substring(inline.end()).strip());
                b.aliases.add(a);
                target = a;
            } else {
                b.name.append(p);
                target = b.name;
            }
            parties.add(b);
        }
        splitLastAnd(parties, firstNew);
    }

    /**
     * Joins "Merrill Lynch", "Pierce", "Fenner &amp; Smith" back into one firm name, and single
     * words before a suffix ("Becton", "Dickinson", "and Company") into the name they start.
     */
    private static List<String> joinFirmNames(List<String> parts) {
        List<String> out = new ArrayList<>(parts);
        for (int i = 2; i < out.size(); i++) {
            if (leadingSuffix(out.get(i)) == null
                    || !isSingleWord(out.get(i - 1))
                    || !isSingleWord(out.get(i - 2))) {
                continue;
            }
            int j = i - 2;
            while (j - 1 >= 0 && isSingleWord(out.get(j - 1))) {
                j--;
            }
            String joined = String.join(", ", out.subList(j, i));
            for (int k = i - 1; k >= j; k--) {
                out.remove(k);
            }
            out.add(j, joined);
            i = j + 1;
        }
        for (int i = 1; i < out.size(); i++) {
            if (!out.get(i).contains("&")) {
                continue;
            }
            int j = i;
            while (j - 1 >= 0 && isSingleWord(out.get(j - 1))) {
                j--;
            }
            if (j == i) {
                continue;
            }
            if (j - 1 >= 0 && leadingSuffix(out.get(j - 1)) == null) {
                j--;
            }
            String joined = String.join(", ", out.subList(j, i + 1));
            for (int k = i; k >= j; k--) {
                out.remove(k);
            }
            out.add(j, joined);
            i = j;
        }
        return out;
    }

    /**
     * Returns whether a party name reads as a company rather than a person: it carries a company
     * word or suffix, an ampersand or a digit.
     *
     * @param name the party name
     * @return true for a company or other organisation
     */
    static boolean looksLikeOrganisation(String name) {
        return ORGANISATION.matcher(name).find();
    }

    /**
     * Splits the last party of a chunk on "and", as in "A, B and C": on the first "and" when the
     * words before it read as a person's name, else on the last.
     */
    private static void splitLastAnd(List<Builder> parties, int firstNew) {
        if (parties.size() <= firstNew) {
            return;
        }
        Builder last = parties.get(parties.size() - 1);
        if (!last.aliases.isEmpty()) {
            // "Henry Ford f/k/a Cleothus Lefty Jackson and Fallcatcher, Inc.": the "and" ends the
            // alias
            StringBuilder alias = last.aliases.get(last.aliases.size() - 1);
            int and = andSplit(alias.toString());
            if (and > 0) {
                Builder next = new Builder();
                next.name.append(alias.substring(and + 5).strip());
                alias.setLength(and);
                parties.add(next);
                return;
            }
        }
        String name = last.name.toString();
        int and = andSplit(name);
        if (and <= 0) {
            return;
        }
        Builder first = new Builder();
        first.name.append(name.substring(0, and).strip());
        last.name.setLength(0);
        last.name.append(name.substring(and + 5).strip());
        parties.add(parties.size() - 1, first);
    }

    /**
     * Returns where to split a name on " and ", or -1 to keep it whole: the first "and" when the
     * words before it read as a person's name, else the last, unless the words after it continue a
     * name ("Oil and Gas", "and Company") or start in lower case.
     */
    private static int andSplit(String name) {
        int and = name.indexOf(" and ");
        if (and < 0) {
            return -1;
        }
        String head = name.substring(0, and).strip();
        if (!PERSON.matcher(head).matches() || looksLikeOrganisation(head)) {
            and = name.lastIndexOf(" and ");
        }
        String left = name.substring(0, and).strip();
        String right = name.substring(and + 5).strip();
        if (left.isEmpty()
                || right.isEmpty()
                || NO_SPLIT_AFTER_AND.matcher(right).find()
                || !Character.isUpperCase(right.charAt(0))) {
            return -1;
        }
        return and;
    }

    private static String leadingSuffix(String part) {
        String[] words = part.split("\\s+", 2);
        if (SUFFIXES.contains(words[0].toLowerCase(Locale.ROOT))) {
            return words[0];
        }
        String noAnd = part.replaceFirst("(?i)^and\\s+", "");
        if (!noAnd.equals(part) && SUFFIXES.contains(noAnd.toLowerCase(Locale.ROOT))) {
            return part;
        }
        return null;
    }

    private static boolean isSingleWord(String part) {
        return !part.contains(" ") && leadingSuffix(part) == null && !part.isEmpty();
    }

    private static String clean(String s) {
        return s.replace(COMMA, ',')
                .replace(SEMICOLON, ';')
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\s,;]+|[\\s,;]+$", "")
                .strip();
    }

    /** A party while the caption is read. */
    private static final class Builder {
        private final StringBuilder name = new StringBuilder();
        private final List<StringBuilder> aliases = new ArrayList<>();
    }
}
