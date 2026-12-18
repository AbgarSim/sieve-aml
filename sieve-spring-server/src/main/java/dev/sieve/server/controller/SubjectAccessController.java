package dev.sieve.server.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.store.subjectaccess.SubjectAccess;
import dev.sieve.store.subjectaccess.SubjectAccessItems;
import dev.sieve.store.subjectaccess.SubjectAccessLetter;
import dev.sieve.store.subjectaccess.SubjectAccessRequest;
import dev.sieve.store.subjectaccess.SubjectAccessResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Drafts the answer to a data subject access request (Article 15 GDPR) from the screenings,
 * decisions and monitoring stored for a customer. Behind the same bearer token as the audit trail.
 */
@RestController
@RequestMapping("/api/v1/subject-access")
@Tag(
        name = "Subject access",
        description = "Draft the answer to a data subject access request (Article 15 GDPR)")
public class SubjectAccessController {

    /** The media type of the letter. */
    static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

    private final SubjectAccess subjectAccess;
    private final ObjectMapper objectMapper;

    /**
     * Creates the controller.
     *
     * @param subjectAccess drafts the reports
     * @param objectMapper writes the letter's nested values
     */
    public SubjectAccessController(SubjectAccess subjectAccess, ObjectMapper objectMapper) {
        this.subjectAccess = subjectAccess;
        this.objectMapper = objectMapper;
    }

    /**
     * Lists what is stored about the requester, for review before the report is made.
     *
     * @param request the request; needs {@code receivedOn} and a reference or a name
     * @return the items, oldest first, with hints on what to check
     */
    @PostMapping("/items")
    @Operation(
            summary = "List what is stored about a requester",
            description =
                    "Finds the screenings, alert decisions and monitoring stored under the given"
                            + " customer references, and screenings of the given names. Review"
                            + " the items, then make the report naming those to withhold or"
                            + " exclude.")
    public SubjectAccessItems items(@RequestBody SubjectAccessRequest request) {
        return subjectAccess.find(request);
    }

    /**
     * Makes the report and records the answer in the audit trail.
     *
     * @param request the request with the items to withhold or exclude
     * @param format {@code json} (default) for the report and the firm's record, {@code markdown}
     *     for the letter alone
     * @param actor who made it
     * @return the report
     */
    @PostMapping("/report")
    @Operation(
            summary = "Draft the answer to a subject access request",
            description =
                    "Returns the Article 15 information and a copy of the data, leaving out"
                            + " withheld and excluded items without a trace, plus the firm's own"
                            + " record of the answer (also stored in the audit trail). With"
                            + " format=markdown, returns the letter alone. Always a draft for a"
                            + " person to check and send.")
    public ResponseEntity<?> report(
            @RequestBody SubjectAccessRequest request,
            @RequestParam(defaultValue = "json") String format,
            @RequestHeader(value = ScreeningController.ACTOR_HEADER, required = false)
                    String actor) {
        SubjectAccessResult result = subjectAccess.report(request, actor);
        if ("markdown".equalsIgnoreCase(format)) {
            return ResponseEntity.ok()
                    .contentType(MARKDOWN)
                    .header("X-Sieve-Report-Id", result.report().reportId())
                    .body(SubjectAccessLetter.markdown(result.report(), objectMapper));
        }
        return ResponseEntity.ok(result);
    }
}
