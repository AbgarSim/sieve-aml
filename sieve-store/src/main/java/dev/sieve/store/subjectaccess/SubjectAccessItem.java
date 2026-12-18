package dev.sieve.store.subjectaccess;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;
import java.util.Objects;

/**
 * One piece of stored data about the requester: a screening, a decision on one of its alerts, a
 * monitored customer entry or a monitoring change.
 *
 * @param id the item's id, used to withhold or exclude it, such as {@code screening:<uuid>}
 * @param type {@code SCREENING}, {@code DECISION}, {@code MONITORING} or {@code MONITORING_CHANGE}
 * @param at when it was recorded, ISO-8601
 * @param reference the customer reference it was stored under, may be {@code null}
 * @param summary one line describing it
 * @param data the data itself, without staff names
 * @param check why the analyst should look at it before disclosing it, or {@code null}
 */
@Schema(description = "One piece of stored data about the requester")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SubjectAccessItem(
        String id,
        String type,
        String at,
        String reference,
        String summary,
        Map<String, Object> data,
        String check) {

    public SubjectAccessItem {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(at, "at must not be null");
        Objects.requireNonNull(summary, "summary must not be null");
        data = data == null ? Map.of() : data;
    }

    /**
     * The same item without the analyst hint, as it goes into the report.
     *
     * @return the item for the requester
     */
    SubjectAccessItem forSubject() {
        return new SubjectAccessItem(id, type, at, reference, summary, data, null);
    }
}
