package dev.sieve.store.onboarding;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The result of an onboarding scan, in the shape the dashboard's onboarding page reads.
 *
 * @param caseId the stored case's id
 * @param createdAt when the scan ran
 * @param verdict clear, review or match
 * @param reasons why, one line per party or wallet that needs attention
 * @param parties each party's and wallet's result
 * @param faceHints always empty: the server does not receive faces
 * @param dataset the data screened against
 * @param threshold the threshold used
 * @param auditId id of the audit record storing this screening, or {@code null}
 */
public record OnboardingResponseDto(
        String caseId,
        Instant createdAt,
        String verdict,
        List<String> reasons,
        List<PartyResultDto> parties,
        List<Object> faceHints,
        DatasetDto dataset,
        double threshold,
        @JsonInclude(JsonInclude.Include.NON_NULL)
                @Schema(
                        description =
                                "Id of the audit record that stores this screening; absent when"
                                        + " it could not be stored",
                        nullable = true)
                UUID auditId) {

    /**
     * Returns this response with the id of its audit record.
     *
     * @param id the audit record id
     * @return the response
     */
    public OnboardingResponseDto withAuditId(UUID id) {
        return new OnboardingResponseDto(
                caseId, createdAt, verdict, reasons, parties, faceHints, dataset, threshold, id);
    }

    /**
     * One party's or wallet's result.
     *
     * @param party the party as sent, or {@code {role: wallet, name: address}}
     * @param hits the records found
     * @param verdict clear, review or match
     * @param notes notes such as a missing date of birth
     */
    public record PartyResultDto(
            Object party, List<HitDto> hits, String verdict, List<String> notes) {}

    /**
     * A record found.
     *
     * @param key SOURCE/id, as the dashboard keys records
     * @param name the record's primary name
     * @param source the list id
     * @param sourceName the list's name
     * @param topics risk topics
     * @param type the record type
     * @param score the score with facts weighed in
     * @param nameScore the name's own score
     * @param evidence how each fact compared
     * @param reason why it counts
     * @param strong whether it is a match rather than one to review
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HitDto(
            String key,
            String name,
            String source,
            String sourceName,
            List<String> topics,
            String type,
            double score,
            Double nameScore,
            List<EvidenceDto> evidence,
            String reason,
            boolean strong) {}

    /**
     * How one fact compared with the record.
     *
     * @param field the fact
     * @param outcome MATCH, PARTIAL, MISMATCH or NOT_ON_RECORD
     * @param value the record's value
     */
    public record EvidenceDto(String field, String outcome, String value) {}

    /**
     * The data screened against.
     *
     * @param label what it is
     * @param date when it was last loaded, YYYY-MM-DD
     * @param lists how many lists are loaded
     * @param records how many records are loaded
     */
    public record DatasetDto(String label, String date, int lists, int records) {}
}
