package dev.sieve.server.decision;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.dto.HitDecisionDto;
import dev.sieve.server.dto.MatchResultDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import dev.sieve.store.audit.AuditTrail;
import dev.sieve.store.decision.AlertDecision;
import dev.sieve.store.decision.AlertDecisionStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Alert handling (roadmap 4.4) on the Spring server: the shared {@link
 * dev.sieve.store.decision.AlertDecisions} with its settings from {@link SieveProperties}, and
 * marking of the server's screening responses.
 */
public class AlertDecisions extends dev.sieve.store.decision.AlertDecisions {

    /**
     * Creates the service.
     *
     * @param store where decisions are kept
     * @param trail the screenings decisions are taken on
     * @param recorder stores each decision and review in the audit trail
     * @param index the loaded records, for the digest of a decided record
     * @param properties the second-review setting
     * @param objectMapper reads stored screening results
     */
    public AlertDecisions(
            AlertDecisionStore store,
            AuditTrail trail,
            ScreeningAuditRecorder recorder,
            EntityIndex index,
            SieveProperties properties,
            ObjectMapper objectMapper) {
        super(store, trail, recorder, index, properties.decisions().secondReview(), objectMapper);
    }

    /**
     * Marks a screening response's results with the decisions in force for the customer, and counts
     * the results that still alert. Without a reference, or when the decisions cannot be read, the
     * response is returned unchanged.
     *
     * @param reference the customer, from {@code X-Sieve-Reference}, may be {@code null}
     * @param results the results behind the response, in the same order
     * @param response the response
     * @return the marked response
     */
    public ScreeningResponseDto mark(
            String reference, List<MatchResult> results, ScreeningResponseDto response) {
        Optional<Map<String, AlertDecision>> decisions = forMarking(reference);
        if (decisions.isEmpty()) {
            return response;
        }
        List<MatchResultDto> marked = new ArrayList<>(response.results().size());
        int open = 0;
        for (int i = 0; i < response.results().size(); i++) {
            MatchResultDto dto = response.results().get(i);
            SanctionedEntity e = i < results.size() ? results.get(i).entity() : null;
            HitMark m = markOf(decisions.get(), e);
            if (m == null) {
                marked.add(dto);
                open++;
                continue;
            }
            AlertDecision d = m.decision();
            marked.add(
                    dto.withDecision(
                            new HitDecisionDto(
                                    d.id(),
                                    d.decision(),
                                    d.decidedBy(),
                                    d.decidedAt(),
                                    d.note(),
                                    m.recordChanged())));
            if (m.open()) {
                open++;
            }
        }
        return response.withDecisions(marked, open);
    }
}
