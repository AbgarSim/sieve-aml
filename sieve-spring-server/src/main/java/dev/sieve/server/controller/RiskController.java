package dev.sieve.server.controller;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.risk.RiskApi;
import dev.sieve.server.config.SieveProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Behavioural risk of each subject in a batch of transactions, with every counterparty screened
 * against the loaded lists. Same request and response as the Vert.x server ({@link RiskApi}).
 */
@RestController
@RequestMapping("/api/v1/risk")
@Tag(name = "Risk", description = "Behavioural risk scoring of transactions")
public class RiskController {

    private final MatchEngine matchEngine;
    private final EntityIndex entityIndex;
    private final SieveProperties properties;

    /**
     * Creates the controller.
     *
     * @param matchEngine screens counterparties
     * @param entityIndex the loaded records
     * @param properties the default screening threshold
     */
    public RiskController(
            MatchEngine matchEngine, EntityIndex entityIndex, SieveProperties properties) {
        this.matchEngine = matchEngine;
        this.entityIndex = entityIndex;
        this.properties = properties;
    }

    /**
     * Scores each subject's transactions.
     *
     * @param body {@code transactions} and an optional {@code threshold}
     * @return one assessment per subject, or 400 with {@code error} when the request is malformed
     */
    @PostMapping("/assess")
    @Operation(
            summary = "Score transaction behaviour",
            description =
                    "Scores each subject's transactions with the behavioural rules (structuring,"
                            + " velocity, round amounts, high-risk jurisdictions, listed"
                            + " counterparties, pass-through).")
    @ApiResponse(responseCode = "200", description = "One assessment per subject")
    @ApiResponse(responseCode = "400", description = "Malformed request")
    public ResponseEntity<Map<String, Object>> assess(@RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(
                    new RiskApi(matchEngine, entityIndex, properties.screening().defaultThreshold())
                            .assess(body));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }
}
