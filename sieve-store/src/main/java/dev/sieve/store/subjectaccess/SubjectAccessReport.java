package dev.sieve.store.subjectaccess;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;

/**
 * The answer to a subject access request as the requester receives it: the information Article
 * 15(1) and (2) GDPR lists, and a copy of the data (Article 15(3)). It says nothing about items
 * that were withheld or excluded.
 *
 * @param reportId the report's id
 * @param createdAt when it was made, ISO-8601
 * @param status always {@code DRAFT}: a person checks and sends it
 * @param subjectName the requester
 * @param receivedOn the day the request arrived
 * @param dueBy one month after {@code receivedOn} (Article 12(3))
 * @param controller the firm answering
 * @param contact where to reach it
 * @param note the cover note
 * @param sections the information Article 15 requires, one section per point
 * @param data the copy of the data
 */
@Schema(description = "The answer to a subject access request, as the requester receives it")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SubjectAccessReport(
        String reportId,
        String createdAt,
        String status,
        String subjectName,
        String receivedOn,
        String dueBy,
        String controller,
        String contact,
        String note,
        List<Section> sections,
        List<SubjectAccessItem> data) {

    public SubjectAccessReport {
        Objects.requireNonNull(reportId, "reportId must not be null");
        sections = List.copyOf(sections);
        data = List.copyOf(data);
    }

    /**
     * One point of the information Article 15 requires.
     *
     * @param article the provision, such as {@code Art. 15(1)(a)}
     * @param heading the heading on the letter
     * @param text what it says
     */
    @Schema(description = "One point of the information Article 15 GDPR requires")
    public record Section(String article, String heading, String text) {}
}
