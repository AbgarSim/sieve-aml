package dev.sieve.store.subjectaccess;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * A data subject's request for access to their data (Article 15 GDPR and UK GDPR), as the analyst
 * handling it enters it.
 *
 * @param subjectName the requester's name as it goes on the letter
 * @param receivedOn the day the request arrived, {@code YYYY-MM-DD}; the answer is due one month
 *     later
 * @param references the customer references the requester is known by in screening requests
 * @param names names to look for among screenings sent without a reference; every record found this
 *     way must be checked before it is disclosed
 * @param withhold ids of items held back under an exemption, such as one that would tip the
 *     requester off about a suspicion report; they leave no trace in the report
 * @param exclude ids of items that turned out not to be about the requester
 * @param controller the firm answering, as named on the letter
 * @param contact where the requester can reach the firm or its data protection officer
 * @param recipients who receives the data, in the firm's words; a default sentence when blank
 * @param retention how long the data is kept, in the firm's words; worked out from the audit
 *     retention setting when blank
 * @param supervisoryAuthority the authority the requester can complain to; a general sentence when
 *     blank
 * @param note a cover note for the letter, may be blank
 */
@Schema(description = "A data subject access request (Article 15 GDPR) as the analyst enters it")
public record SubjectAccessRequest(
        @Schema(example = "Jane Example") String subjectName,
        @Schema(example = "2026-12-18") String receivedOn,
        @Schema(example = "[\"CUST-1042\"]") List<String> references,
        List<String> names,
        List<String> withhold,
        List<String> exclude,
        @Schema(example = "Example Bank Ltd") String controller,
        @Schema(example = "dpo@example.com") String contact,
        String recipients,
        String retention,
        String supervisoryAuthority,
        String note) {

    /** Fills empty lists and trims text so callers need not send every field. */
    public SubjectAccessRequest {
        references = clean(references);
        names = clean(names);
        withhold = clean(withhold);
        exclude = clean(exclude);
        subjectName = strip(subjectName);
        receivedOn = strip(receivedOn);
        controller = strip(controller);
        contact = strip(contact);
        recipients = strip(recipients);
        retention = strip(retention);
        supervisoryAuthority = strip(supervisoryAuthority);
        note = strip(note);
    }

    private static List<String> clean(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::strip)
                .distinct()
                .toList();
    }

    private static String strip(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
