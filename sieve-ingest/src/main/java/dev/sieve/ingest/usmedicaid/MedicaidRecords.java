package dev.sieve.ingest.usmedicaid;

import dev.sieve.core.model.Address;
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
import dev.sieve.core.model.ScriptType;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;

/**
 * Names, cells and records shared by the state Medicaid exclusion lists that publish a workbook
 * with one provider a row: telling a business from a person, splitting a person's name, reading
 * text and date cells, and building the debarment record.
 */
final class MedicaidRecords {

    private static final DataFormatter FORMAT = new DataFormatter(Locale.ROOT);
    private static final Pattern COMPANY =
            Pattern.compile(
                    "\\b(LLC|L\\.L\\.C|INC|INCORPORATED|PC|P\\.C|PLLC|LLP|LTD|CORP|CORPORATION"
                            + "|CO|COMPANY|LAB|LABS|LABORATORY|LABORATORIES|CENTER|CENTRE|SERVICES"
                            + "|SERVICE|CARE|HOMECARE|HOSPICE|COUNSELING|CLINIC|PHARMACY|HEALTH"
                            + "|HEALTHCARE|MEDICAL|TRANSPORTATION|TRANSPORT|TRANSP|AGENCY|GROUP"
                            + "|ASSOCIATES|SUPPLY|SOLUTIONS|HOME|HOMES|DIAGNOSTICS|THERAPY|REHAB"
                            + "|FOUNDATION|ENTERPRISES|SYSTEMS|AMBULANCE|DENTAL|WELLNESS|RECOVERY"
                            + "|PATHOLOGY|TOXICOLOGY|HOSPITAL|INSTITUTE|NETWORK|PARTNERS|RESOURCES"
                            + "|LIVING|HOPE|PRACTICE|PHYSICIANS|ORTHOTICS|PROSTHETICS|EQUIPMENT"
                            + "|DME|SPECIALISTS|MANAGEMENT|PROGRAM|PROGRAMS)\\b",
                    Pattern.CASE_INSENSITIVE);
    private static final Set<String> SUFFIXES = Set.of("JR", "SR", "II", "III", "IV");
    private static final Set<String> CREDENTIALS =
            Set.of(
                    "MD", "DO", "DDS", "DMD", "DPM", "PHD", "DC", "OD", "RN", "LPN", "NP", "APRN",
                    "CRNA", "PA-C", "LCSW", "LPC", "PT", "PSYD");
    private static final List<DateTimeFormatter> DATES =
            List.of(
                    DateTimeFormatter.ofPattern("M/d/yyyy"),
                    DateTimeFormatter.ofPattern("M/d/yy"),
                    DateTimeFormatter.ofPattern("yyyy-MM-dd"));

    private MedicaidRecords() {}

    /** Whether a listed name reads as a business rather than a person. */
    static boolean isCompany(String name) {
        return COMPANY.matcher(name).find();
    }

    /** A business or other name kept whole. */
    static NameInfo whole(String name, NameType type) {
        return new NameInfo(
                name, null, null, null, null, type, NameStrength.STRONG, ScriptType.LATIN);
    }

    /**
     * A person from separate name parts; a credential ("MD") or suffix ("JR") written after the
     * surname is dropped or kept as the suffix.
     */
    static NameInfo person(String given, String middle, String family) {
        String suffix = null;
        List<String> tokens = new ArrayList<>(List.of(family.strip().split("\\s+")));
        while (tokens.size() > 1) {
            String last = norm(tokens.get(tokens.size() - 1));
            if (CREDENTIALS.contains(last)) {
                tokens.remove(tokens.size() - 1);
            } else if (SUFFIXES.contains(last) && suffix == null) {
                suffix = tokens.remove(tokens.size() - 1);
            } else {
                break;
            }
        }
        String surname = String.join(" ", tokens);
        StringBuilder full = new StringBuilder();
        if (given != null && !given.isBlank()) {
            full.append(given.strip()).append(' ');
        }
        if (middle != null && !middle.isBlank()) {
            full.append(middle.strip()).append(' ');
        }
        full.append(surname);
        if (suffix != null) {
            full.append(' ').append(suffix);
        }
        return new NameInfo(
                full.toString(),
                given == null || given.isBlank() ? null : given.strip(),
                surname,
                middle == null || middle.isBlank() ? null : middle.strip(),
                null,
                NameType.PRIMARY,
                NameStrength.STRONG,
                ScriptType.LATIN);
    }

    /** A person written "LAST, FIRST M" (also "LAST MD, FIRST" and "LAST, SR., FIRST"). */
    static NameInfo lastFirst(String listed) {
        String[] parts = listed.split("\\s*,\\s*");
        if (parts.length < 2) {
            return whole(listed, NameType.PRIMARY);
        }
        StringBuilder family = new StringBuilder(parts[0]);
        StringBuilder given = new StringBuilder();
        for (int i = 1; i < parts.length; i++) {
            String p = norm(parts[i]);
            if (SUFFIXES.contains(p)) {
                family.append(' ').append(parts[i]);
            } else if (!CREDENTIALS.contains(p) && !parts[i].isBlank()) {
                given.append(given.isEmpty() ? "" : " ").append(parts[i]);
            }
        }
        if (given.isEmpty()) {
            return whole(listed, NameType.PRIMARY);
        }
        return person(given.toString(), null, family.toString());
    }

    /** A person written "First M. Last", the surname being the last word. */
    static NameInfo firstLast(String listed) {
        List<String> tokens = new ArrayList<>(List.of(listed.strip().split("\\s+")));
        String suffix = null;
        while (tokens.size() > 2) {
            String last = norm(tokens.get(tokens.size() - 1));
            if (CREDENTIALS.contains(last)) {
                tokens.remove(tokens.size() - 1);
            } else if (SUFFIXES.contains(last) && suffix == null) {
                suffix = tokens.remove(tokens.size() - 1);
            } else {
                break;
            }
        }
        if (tokens.size() < 2) {
            return whole(listed, NameType.PRIMARY);
        }
        String family = tokens.remove(tokens.size() - 1);
        return person(
                String.join(" ", tokens), null, suffix == null ? family : family + " " + suffix);
    }

    private static String norm(String token) {
        return token.strip().toUpperCase(Locale.ROOT).replace(".", "").replace(",", "");
    }

    /** A cell's text with spaces collapsed, or {@code null} when it is blank or missing. */
    static String text(Row row, Integer index) {
        if (row == null || index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        String value =
                FORMAT.formatCellValue(cell).replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
        return value.isEmpty() ? null : value;
    }

    /**
     * A date cell: an Excel serial number (whatever its display format) or text in "M/d/yyyy",
     * "M/d/yy" or ISO form; {@code null} for anything else.
     */
    static LocalDate date(Row row, Integer index) {
        if (row == null || index == null) {
            return null;
        }
        Cell cell = row.getCell(index);
        if (cell == null) {
            return null;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            double serial = cell.getNumericCellValue();
            if (serial > 1 && serial < 100000) {
                LocalDateTime when = DateUtil.getLocalDateTime(serial);
                return when == null ? null : when.toLocalDate();
            }
            return null;
        }
        return date(text(row, index));
    }

    /** A date written "M/d/yyyy", "M/d/yy" or ISO; {@code null} for anything else. */
    static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        for (DateTimeFormatter f : DATES) {
            try {
                return LocalDate.parse(value.strip(), f);
            } catch (DateTimeParseException e) {
                // try the next layout
            }
        }
        return null;
    }

    /** NPIs in a cell that may hold several ("1104034701; 1558536714") or "N/A". */
    static List<Identifier> npis(String cell) {
        return identifiers(cell, "National Provider Identifier (NPI)");
    }

    /** Identifiers in a cell separated by commas or semicolons; "N/A" and blanks are skipped. */
    static List<Identifier> identifiers(String cell, String label) {
        List<Identifier> ids = new ArrayList<>();
        if (cell == null) {
            return ids;
        }
        for (String part : cell.split("[,;]")) {
            String value = part.strip();
            if (!value.isEmpty()
                    && !value.equalsIgnoreCase("N/A")
                    && !value.equalsIgnoreCase("NA")) {
                ids.add(new Identifier(IdentifierType.OTHER, value, "US", label));
            }
        }
        return ids;
    }

    /** Builds one debarment record of a state Medicaid list. */
    static SanctionedEntity entity(
            String id,
            boolean person,
            ListSource source,
            NameInfo name,
            List<NameInfo> aliases,
            List<Address> addresses,
            List<Identifier> identifiers,
            List<LocalDate> datesOfBirth,
            String remarks,
            SanctionsProgram program,
            LocalDate listed,
            Instant now) {
        return new SanctionedEntity(
                id,
                person ? EntityType.INDIVIDUAL : EntityType.ENTITY,
                source,
                name,
                aliases,
                addresses,
                identifiers,
                List.of(),
                List.of(),
                datesOfBirth,
                List.of(),
                remarks,
                List.of(program),
                listed == null ? null : listed.atStartOfDay(ZoneOffset.UTC).toInstant(),
                now,
                Set.of(RiskTopic.DEBARMENT),
                List.of());
    }
}
