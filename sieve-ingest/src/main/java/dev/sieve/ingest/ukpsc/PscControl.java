package dev.sieve.ingest.ukpsc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * What the UK register of people with significant control (PSC) says about how a person or company
 * controls a UK company: its natures of control, such as {@code
 * ownership-of-shares-75-to-100-percent}.
 *
 * <p>Companies House states shares and voting rights in bands (more than 25% to 50%, more than 50%
 * to less than 75%, 75% or more), and the right to appoint or remove a majority of the board as a
 * separate nature. The same natures also come with an {@code -as-firm} or {@code -as-trust} suffix
 * when the person holds them through a firm or trust, and in a limited liability partnership form.
 *
 * @param natures the natures of control as the register writes them, in its order
 */
record PscControl(List<String> natures) {

    PscControl {
        natures = List.copyOf(Objects.requireNonNull(natures, "natures"));
    }

    /**
     * Whether the natures amount to control of the company: more than half of the shares, the votes
     * or the surplus assets, or the right to appoint and remove a majority of the board. A holding
     * of 25% to 50% does not count on its own, nor does "significant influence or control".
     *
     * @return {@code true} when the holder controls the company
     */
    boolean majority() {
        for (String nature : natures) {
            String n = nature.toLowerCase(Locale.ROOT);
            if (n.startsWith("part-")) {
                continue;
            }
            if (n.startsWith("ownership-of-shares-50-to-75")
                    || n.startsWith("ownership-of-shares-75-to-100")
                    || n.startsWith("voting-rights-50-to-75")
                    || n.startsWith("voting-rights-75-to-100")
                    || n.startsWith("right-to-share-surplus-assets-50-to-75")
                    || n.startsWith("right-to-share-surplus-assets-75-to-100")
                    || n.startsWith("right-to-appoint-and-remove-directors")
                    || n.startsWith("right-to-appoint-and-remove-members")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The lower bound of the largest share band stated for shares, votes or surplus assets, such as
     * {@code 75.0} for "75% or more", or {@code null} when no band is stated.
     *
     * @return the share in percent, or {@code null}
     */
    Double share() {
        Double share = null;
        for (String nature : natures) {
            String n = nature.toLowerCase(Locale.ROOT);
            if (n.startsWith("part-")
                    || !(n.startsWith("ownership-of-shares-")
                            || n.startsWith("voting-rights-")
                            || n.startsWith("right-to-share-surplus-assets-"))) {
                continue;
            }
            double band =
                    n.contains("-75-to-100-")
                            ? 75
                            : n.contains("-50-to-75-")
                                    ? 50
                                    : n.contains("-25-to-50-") || n.contains("-more-than-25-")
                                            ? 25
                                            : 0;
            if (band > 0 && (share == null || band > share)) {
                share = band;
            }
        }
        return share;
    }

    /**
     * The natures in plain words, joined by commas, such as "75% or more of shares, 75% or more of
     * voting rights, appoints the board".
     *
     * @return the description, never {@code null}
     */
    String describe() {
        List<String> parts = new ArrayList<>();
        for (String nature : natures) {
            String part = describe(nature.toLowerCase(Locale.ROOT));
            if (!parts.contains(part)) {
                parts.add(part);
            }
        }
        return String.join(", ", parts);
    }

    private static String describe(String nature) {
        String how = "";
        if (nature.contains("-as-trust")) {
            how = " as trustee";
        } else if (nature.contains("-as-firm")) {
            how = " through a firm";
        }
        String band =
                nature.contains("-75-to-100-")
                        ? "75% or more of "
                        : nature.contains("-50-to-75-")
                                ? "more than 50% of "
                                : nature.contains("-25-to-50-")
                                                || nature.contains("-more-than-25-percent")
                                        ? "more than 25% of "
                                        : "";
        if (nature.startsWith("ownership-of-shares-")) {
            return band + "shares" + how;
        }
        if (nature.startsWith("voting-rights-")) {
            return band + "voting rights" + how;
        }
        if (nature.startsWith("right-to-share-surplus-assets-")) {
            return band + "surplus assets" + how;
        }
        if (nature.startsWith("right-to-appoint-and-remove-")) {
            return "appoints and removes the board" + how;
        }
        if (nature.startsWith("significant-influence-or-control")) {
            return "significant influence or control" + how;
        }
        return nature;
    }
}
