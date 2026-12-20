package dev.sieve.ingest;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.VesselDetails;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns the monthly detention lists of the port State control memoranda of understanding (Tokyo
 * MoU, Black Sea MoU) into vessel records: one record per IMO number, with each detention as a
 * listing reason.
 */
public final class PscDetentions {

    /** How many months of detention lists a provider reads: the current month and the 11 before. */
    public static final int MONTHS = 12;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.uuuu");

    private PscDetentions() {}

    /**
     * One row of a detention list.
     *
     * @param imo the ship's IMO number
     * @param name the ship's name at the detention
     * @param flag the flag, as the list gives it (a name or a code)
     * @param built the date or year of build, as written, or {@code null}
     * @param tonnage the gross tonnage, or {@code null}
     * @param type the ship type, or {@code null}
     * @param classSociety the classification society, or {@code null}
     * @param company the company responsible for the ship, or {@code null}
     * @param place the port of detention, or {@code null}
     * @param detained the date of detention, or {@code null}
     * @param released the date of release, or {@code null} while the ship is still detained
     * @param deficiencies how many deficiencies the list names
     */
    public record Detention(
            String imo,
            String name,
            String flag,
            String built,
            Integer tonnage,
            String type,
            String classSociety,
            String company,
            String place,
            LocalDate detained,
            LocalDate released,
            int deficiencies) {

        /** Validates the IMO number and name. */
        public Detention {
            Objects.requireNonNull(imo, "imo must not be null");
            Objects.requireNonNull(name, "name must not be null");
        }

        /**
         * Describes the detention in one line.
         *
         * @return where and when the ship was detained, when it was released and what was found
         */
        public String line() {
            StringBuilder s = new StringBuilder("Detained");
            if (place != null) {
                s.append(" at ").append(place);
            }
            if (detained != null) {
                s.append(" on ").append(detained);
            }
            s.append(released == null ? ", not released when listed" : ", released " + released);
            if (deficiencies > 0) {
                s.append(" (")
                        .append(deficiencies)
                        .append(deficiencies == 1 ? " deficiency" : " deficiencies")
                        .append(" listed)");
            }
            return s.toString();
        }
    }

    /**
     * Returns the months a provider reads, newest first.
     *
     * @param today today's date
     * @return the current month and the {@value #MONTHS} minus one months before it
     */
    public static List<YearMonth> months(LocalDate today) {
        List<YearMonth> months = new ArrayList<>();
        YearMonth month = YearMonth.from(today);
        for (int i = 0; i < MONTHS; i++) {
            months.add(month.minusMonths(i));
        }
        return months;
    }

    /**
     * Parses a {@code dd.MM.yyyy} date.
     *
     * @param value the date as written, or {@code null}
     * @return the date, or {@code null} when it is blank or not in that form
     */
    public static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.strip(), DAY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Parses a whole number such as a gross tonnage.
     *
     * @param value the number as written, or {@code null}
     * @return the number, or {@code null} when it is not one
     */
    public static Integer number(String value) {
        if (value == null || !value.strip().matches("\\d{1,9}")) {
            return null;
        }
        return Integer.valueOf(value.strip());
    }

    /**
     * Merges detentions into one vessel record per IMO number. The newest detention gives the name,
     * flag and particulars; names used at older detentions become aliases.
     *
     * @param detentions the rows read, in any order
     * @param source the list the records belong to
     * @param idPrefix the id prefix, followed by the IMO number
     * @param program the program each record is listed under
     * @return the vessels, newest detention first
     */
    public static List<SanctionedEntity> toEntities(
            List<Detention> detentions,
            ListSource source,
            String idPrefix,
            SanctionsProgram program) {
        List<Detention> sorted = new ArrayList<>(detentions);
        sorted.sort(
                Comparator.comparing(
                        Detention::detained, Comparator.nullsLast(Comparator.reverseOrder())));
        Map<String, List<Detention>> byImo = new LinkedHashMap<>();
        for (Detention d : sorted) {
            byImo.computeIfAbsent(d.imo(), k -> new ArrayList<>()).add(d);
        }
        List<SanctionedEntity> entities = new ArrayList<>();
        for (Map.Entry<String, List<Detention>> e : byImo.entrySet()) {
            entities.add(toEntity(e.getKey(), e.getValue(), source, idPrefix, program));
        }
        return entities;
    }

    private static SanctionedEntity toEntity(
            String imo,
            List<Detention> detentions,
            ListSource source,
            String idPrefix,
            SanctionsProgram program) {
        Detention latest = detentions.get(0);
        List<NameInfo> aliases = new ArrayList<>();
        List<String> aliasNames = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        LocalDate first = null;
        if (latest.built() != null) {
            remarks.add("Built: " + latest.built());
        }
        if (latest.classSociety() != null) {
            remarks.add("Classification society: " + latest.classSociety());
        }
        for (Detention d : detentions) {
            reasons.add(d.line());
            if (!d.name().equalsIgnoreCase(latest.name()) && !aliasNames.contains(d.name())) {
                aliasNames.add(d.name());
                aliases.add(DebarmentNames.alias(d.name()));
            }
            if (d.company() != null && !remarks.contains("Company: " + d.company())) {
                remarks.add("Company: " + d.company());
            }
            if (d.detained() != null && (first == null || d.detained().isBefore(first))) {
                first = d.detained();
            }
        }
        return new SanctionedEntity(
                        idPrefix + imo,
                        EntityType.VESSEL,
                        source,
                        new NameInfo(
                                latest.name(),
                                null,
                                null,
                                null,
                                null,
                                NameType.PRIMARY,
                                NameStrength.STRONG,
                                DebarmentNames.script(latest.name())),
                        aliases,
                        List.of(),
                        List.of(new Identifier(IdentifierType.IMO_NUMBER, imo, null, null)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        String.join("\n", remarks),
                        List.of(program),
                        first == null ? null : first.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        Instant.now(),
                        Set.of(RiskTopic.REGULATORY),
                        List.of())
                .withListingReasons(reasons)
                .withVessel(
                        new VesselDetails(
                                latest.flag(), latest.type(), null, latest.tonnage(), null));
    }
}
