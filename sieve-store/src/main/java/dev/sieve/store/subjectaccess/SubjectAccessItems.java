package dev.sieve.store.subjectaccess;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The stored data found for a request, for the analyst to review before the report is made.
 *
 * @param items oldest first
 * @param dueBy one month after the request arrived
 * @param truncated whether the search stopped at its limit
 */
@Schema(description = "Stored data found for a subject access request, for review")
public record SubjectAccessItems(List<SubjectAccessItem> items, String dueBy, boolean truncated) {

    public SubjectAccessItems {
        items = List.copyOf(items);
    }
}
