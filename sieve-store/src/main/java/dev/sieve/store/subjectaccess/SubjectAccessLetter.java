package dev.sieve.store.subjectaccess;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collection;
import java.util.Map;

/**
 * Writes a subject access report as a Markdown letter, for the analyst to check, edit and send. The
 * JSON report stays the copy of the data in a machine-readable form.
 */
public final class SubjectAccessLetter {

    private SubjectAccessLetter() {}

    /**
     * Writes the letter.
     *
     * @param report the report
     * @param objectMapper writes nested values
     * @return the letter in Markdown
     */
    public static String markdown(SubjectAccessReport report, ObjectMapper objectMapper) {
        StringBuilder md = new StringBuilder();
        md.append("> DRAFT: check every item before sending. Report ")
                .append(report.reportId())
                .append(", made ")
                .append(report.createdAt())
                .append(".\n\n");
        md.append("# Your request for access to your personal data\n\n");
        md.append("To: ").append(report.subjectName()).append("  \n");
        md.append("From: ").append(report.controller()).append("  \n");
        md.append("Contact: ").append(report.contact()).append("  \n");
        md.append("Request received: ").append(report.receivedOn()).append("  \n");
        md.append("Answer due by: ").append(report.dueBy()).append("\n\n");
        if (report.note() != null) {
            md.append(report.note()).append("\n\n");
        }
        for (SubjectAccessReport.Section s : report.sections()) {
            md.append("## ")
                    .append(s.heading())
                    .append("\n\n")
                    .append(s.text())
                    .append(" (")
                    .append(s.article())
                    .append(" GDPR)\n\n");
        }
        if (!report.data().isEmpty()) {
            md.append("## The records\n\n");
            for (SubjectAccessItem item : report.data()) {
                md.append("### ")
                        .append(item.at(), 0, Math.min(10, item.at().length()))
                        .append(": ")
                        .append(item.summary())
                        .append("\n\n");
                if (item.reference() != null) {
                    md.append("- reference: ").append(item.reference()).append('\n');
                }
                for (Map.Entry<String, Object> e : item.data().entrySet()) {
                    md.append("- ")
                            .append(e.getKey())
                            .append(": ")
                            .append(value(e.getValue(), objectMapper))
                            .append('\n');
                }
                md.append('\n');
            }
        }
        return md.toString();
    }

    private static String value(Object v, ObjectMapper objectMapper) {
        if (v == null) {
            return "";
        }
        if (v instanceof Map<?, ?> || v instanceof Collection<?>) {
            if (v instanceof Map<?, ?> m && m.isEmpty()
                    || v instanceof Collection<?> c && c.isEmpty()) {
                return "none";
            }
            try {
                return "`" + objectMapper.writeValueAsString(v) + "`";
            } catch (JsonProcessingException e) {
                return String.valueOf(v);
            }
        }
        return String.valueOf(v);
    }
}
