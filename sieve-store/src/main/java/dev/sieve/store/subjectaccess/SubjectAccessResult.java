package dev.sieve.store.subjectaccess;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * What the analyst gets back: the report to send, and the firm's own record of how it was made.
 *
 * @param report the report for the requester
 * @param internal the firm's record; never sent to the requester
 */
@Schema(description = "A subject access report and the firm's own record of it")
public record SubjectAccessResult(SubjectAccessReport report, Internal internal) {

    /**
     * The firm's record of the answer, kept in the audit trail.
     *
     * @param auditId the audit record of the answer, {@code null} if it could not be stored
     * @param contentHash SHA-256 of the report as JSON, so the copy sent can be proven later
     * @param disclosed ids of the items in the report
     * @param withheld ids held back under an exemption
     * @param excluded ids found that were not about the requester
     * @param unchecked ids in the report that carried a check hint
     * @param truncated whether the search stopped at its limit, so items may be missing
     */
    @Schema(description = "The firm's own record of a subject access report")
    public record Internal(
            String auditId,
            String contentHash,
            List<String> disclosed,
            List<String> withheld,
            List<String> excluded,
            List<String> unchecked,
            boolean truncated) {}
}
