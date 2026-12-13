package dev.sieve.core.model;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the IMO numbers a record states, wherever its list puts them.
 *
 * <p>An IMO number stays with a ship for life while its name changes with each owner, so it is the
 * one reliable key between the lists of a ship. Lists write it differently: as an IMO identifier
 * ({@code 9058713} or {@code IMO9058713}), inside another identifier ({@code Vessel Registration
 * Identification IMO 9058713}), in a name ({@code IMO 9058713 ("AVAX")}) or only in the remarks
 * ({@code IMO: 9058713.}).
 */
public final class ImoNumbers {

    /**
     * An IMO number written out: {@code IMO 9058713}, {@code IMO: 9058713}, {@code IMO no.
     * 9058713}.
     */
    private static final Pattern IMO_TEXT =
            Pattern.compile(
                    "\\bIMO\\b[^0-9A-Za-z]{0,3}(?:n(?:o|umber)\\.?\\s*:?\\s*)?(\\d{7})\\b",
                    Pattern.CASE_INSENSITIVE);

    /** The value of an IMO identifier: {@code 9058713} or {@code IMO 9058713}. */
    private static final Pattern IMO_VALUE =
            Pattern.compile("(?:IMO)?\\s*:?\\s*(\\d{7})", Pattern.CASE_INSENSITIVE);

    private ImoNumbers() {}

    /**
     * Returns the IMO numbers a record states in its identifiers or names, or else the one number
     * its remarks state. A remark that names several numbers is about several ships (an owner and
     * its fleet), so it gives none.
     *
     * @param entity the record
     * @return the seven-digit numbers, in the order found; empty when it states none
     */
    public static Set<String> of(SanctionedEntity entity) {
        Set<String> imos = new LinkedHashSet<>();
        for (Identifier identifier : entity.identifiers()) {
            String value = identifier.value().strip();
            if (identifier.type() == IdentifierType.IMO_NUMBER) {
                Matcher m = IMO_VALUE.matcher(value);
                if (m.matches()) {
                    imos.add(m.group(1));
                }
            } else {
                find(value, imos);
            }
        }
        find(entity.primaryName().fullName(), imos);
        for (NameInfo alias : entity.aliases()) {
            find(alias.fullName(), imos);
        }
        if (imos.isEmpty()) {
            Set<String> inRemarks = new LinkedHashSet<>();
            find(entity.remarks(), inRemarks);
            if (inRemarks.size() == 1) {
                imos.addAll(inRemarks);
            }
        }
        return imos.isEmpty() ? Set.of() : Collections.unmodifiableSet(imos);
    }

    private static void find(String text, Set<String> imos) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Matcher m = IMO_TEXT.matcher(text);
        while (m.find()) {
            imos.add(m.group(1));
        }
    }
}
