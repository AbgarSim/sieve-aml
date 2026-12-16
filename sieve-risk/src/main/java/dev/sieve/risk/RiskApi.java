package dev.sieve.risk;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The {@code POST /api/v1/risk/assess} request and response, shared by the Spring Boot and Vert.x
 * servers so both answer the same way.
 *
 * <p>The request is a JSON object with {@code transactions} (each with {@code id}, {@code
 * subjectId}, {@code counterparty}, optional {@code counterpartyCountry}, {@code amount}, {@code
 * currency}, {@code timestamp} and {@code direction}) and an optional {@code threshold}. The
 * response has {@code subjects}, {@code assessments} and {@code assessedAt}.
 */
public final class RiskApi {

    private final MatchEngine matchEngine;
    private final EntityIndex entityIndex;
    private final double defaultThreshold;

    /**
     * Creates the endpoint logic.
     *
     * @param matchEngine screens each counterparty
     * @param entityIndex the loaded records
     * @param defaultThreshold screening threshold when the request gives none
     */
    public RiskApi(MatchEngine matchEngine, EntityIndex entityIndex, double defaultThreshold) {
        this.matchEngine = Objects.requireNonNull(matchEngine, "matchEngine must not be null");
        this.entityIndex = Objects.requireNonNull(entityIndex, "entityIndex must not be null");
        this.defaultThreshold = defaultThreshold;
    }

    /**
     * Scores the behaviour of each subject in the request's transactions.
     *
     * @param body the parsed JSON request
     * @return the JSON response as maps and lists
     * @throws IllegalArgumentException when the request is malformed
     */
    public Map<String, Object> assess(Map<String, ?> body) {
        if (body == null) {
            throw new IllegalArgumentException("request body is required");
        }
        Object raw = body.get("transactions");
        if (!(raw instanceof List<?> rows) || rows.isEmpty()) {
            throw new IllegalArgumentException("transactions is required");
        }
        double threshold = defaultThreshold;
        if (body.get("threshold") instanceof Number number) {
            threshold = number.doubleValue();
        }
        List<Transaction> transactions = new ArrayList<>(rows.size());
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("each transaction must be an object");
            }
            transactions.add(toTransaction(map));
        }
        BehaviouralRiskScorer scorer =
                BehaviouralRiskScorer.withDefaultRules(
                        RiskConfig.defaults(),
                        new MatchEngineScreener(matchEngine, entityIndex, threshold));
        List<Map<String, Object>> assessments = new ArrayList<>();
        for (RiskAssessment assessment : scorer.assessAll(transactions)) {
            assessments.add(toMap(assessment));
        }
        Map<String, Object> response = new LinkedHashMap<>(3);
        response.put("subjects", assessments.size());
        response.put("assessments", assessments);
        response.put("assessedAt", Instant.now().toString());
        return response;
    }

    private static Transaction toTransaction(Map<?, ?> row) {
        try {
            String country = (String) row.get("counterpartyCountry");
            Object amount = row.get("amount");
            Object timestamp = row.get("timestamp");
            if (amount == null || timestamp == null) {
                throw new IllegalArgumentException("amount and timestamp are required");
            }
            return new Transaction(
                    String.valueOf(row.get("id")),
                    (String) row.get("subjectId"),
                    (String) row.get("counterparty"),
                    country == null || country.isBlank() ? Optional.empty() : Optional.of(country),
                    new BigDecimal(String.valueOf(amount)),
                    (String) row.get("currency"),
                    Instant.parse(String.valueOf(timestamp)),
                    Direction.fromString((String) row.get("direction")));
        } catch (ClassCastException | NullPointerException | java.time.DateTimeException e) {
            throw new IllegalArgumentException("invalid transaction: " + e.getMessage(), e);
        }
    }

    private static Map<String, Object> toMap(RiskAssessment assessment) {
        List<Map<String, Object>> signals = new ArrayList<>();
        for (RiskSignal signal : assessment.signals()) {
            Map<String, Object> map = new LinkedHashMap<>(3);
            map.put("rule", signal.rule());
            map.put("points", signal.points());
            map.put("detail", signal.detail());
            signals.add(map);
        }
        Map<String, Object> map = new LinkedHashMap<>(5);
        map.put("subjectId", assessment.subjectId());
        map.put("score", assessment.score());
        map.put("level", assessment.level().name());
        map.put("transactionCount", assessment.transactionCount());
        map.put("signals", signals);
        return map;
    }
}
