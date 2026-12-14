package dev.sieve.server.config;

import dev.sieve.match.EvidenceWeights;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration properties for the Sieve sanctions screening platform.
 *
 * <p>Bound to the {@code sieve} prefix in {@code application.yml}.
 */
@ConfigurationProperties(prefix = "sieve")
@Validated
public record SieveProperties(
        @Valid @NotNull Map<String, ListProperties> lists,
        @Valid @NotNull ScreeningProperties screening,
        @Valid @DefaultValue AdverseMediaProperties adverseMedia,
        @Valid @DefaultValue OnboardingProperties onboarding,
        @Valid @DefaultValue ResolutionProperties resolution,
        @Valid @DefaultValue DatasetProperties datasets,
        @Valid @DefaultValue AlertProperties alerts,
        @Valid @DefaultValue AuditProperties audit,
        @Valid @DefaultValue MonitoringProperties monitoring,
        @Valid @DefaultValue DecisionProperties decisions,
        @Valid @DefaultValue QualityProperties quality,
        @Valid @DefaultValue PrivacyProperties privacy) {

    /**
     * Personal data rules (roadmap 4.6).
     *
     * @param accessLog whether each response holding a PEP or relative record is logged on {@code
     *     dev.sieve.personal-data.access}
     * @param removalsFile a file of this deployment's own removals, in the format of the shipped
     *     {@code removals.tsv}, applied on top of it; empty for none
     */
    public record PrivacyProperties(
            @DefaultValue("true") boolean accessLog, @DefaultValue("") String removalsFile) {}

    /**
     * Data quality checks (roadmap 4.5), run on every list each dataset version changes. Each limit
     * is the highest share of failing values a list may have and still pass.
     *
     * @param unusableName records whose primary name is blank or has no letter
     * @param badBirthDate dates of birth in the future or before 1880
     * @param unresolvedCountry country values that resolve to no country
     */
    public record QualityProperties(
            @DefaultValue("0.01") @DecimalMin("0.0") @DecimalMax("1.0") double unusableName,
            @DefaultValue("0.01") @DecimalMin("0.0") @DecimalMax("1.0") double badBirthDate,
            @DefaultValue("0.05") @DecimalMin("0.0") @DecimalMax("1.0") double unresolvedCountry) {}

    /**
     * Alert handling (roadmap 4.4): decisions that confirm or clear a hit.
     *
     * @param secondReview which decisions a second person must approve before they apply: {@code
     *     none}, {@code cleared} (clearances only) or {@code all}
     */
    public record DecisionProperties(
            @DefaultValue("none") @Pattern(regexp = "(?i)none|cleared|all") String secondReview) {

        /**
         * Whether a decision of this kind needs a second reviewer.
         *
         * @param decision {@code CONFIRMED} or {@code CLEARED}
         * @return {@code true} when it does
         */
        public boolean needsReview(String decision) {
            String mode = secondReview == null ? "none" : secondReview.toLowerCase(Locale.ROOT);
            return mode.equals("all") || (mode.equals("cleared") && "CLEARED".equals(decision));
        }
    }

    /**
     * Ongoing monitoring of customer portfolios (roadmap 4.3): stored customers are re-screened
     * after every dataset change.
     *
     * @param enabled whether customers are re-screened when a new dataset version is recorded
     * @param webhookUrl URL each run's new, changed and removed hits are posted to as JSON; empty
     *     for none (changes are still listed at {@code GET /api/v1/monitoring/events})
     */
    public record MonitoringProperties(
            @DefaultValue("true") boolean enabled, @DefaultValue("") String webhookUrl) {}

    /**
     * The screening audit trail (roadmap 4.1).
     *
     * @param readToken bearer token required to read, export or verify the trail at {@code
     *     /api/v1/audit}; while empty those endpoints refuse every request
     * @param retentionDays records older than this many days are removed by the daily purge; 0
     *     keeps them for ever
     * @param purgeCron when the purge runs
     */
    public record AuditProperties(
            @DefaultValue("") String readToken,
            @DefaultValue("0") @Min(0) int retentionDays,
            @DefaultValue("0 30 4 * * *") String purgeCron) {}

    /**
     * Dataset versions (roadmap 3.1): every refresh that changes the data gets a number.
     *
     * @param file JSON-lines file versions are appended to; empty to keep them in memory only
     */
    public record DatasetProperties(@DefaultValue("data/dataset-versions.jsonl") String file) {}

    /**
     * List health alerts (roadmap 3.2).
     *
     * @param webhookUrl URL each alert is posted to as JSON; empty for none (alerts are still
     *     logged and listed at {@code GET /api/v1/alerts})
     * @param maxDropShare a fetch that loses more than this share of a list's records is not
     *     loaded; the previous records stay and an alert is raised
     * @param minRecords lists smaller than this are not drop-checked
     */
    public record AlertProperties(
            @DefaultValue("") String webhookUrl,
            @DefaultValue("0.5") @DecimalMin("0.0") @DecimalMax("1.0") double maxDropShare,
            @DefaultValue("20") @Min(0) int minRecords) {}

    /**
     * Entity resolution (roadmap 2.7): records of one party on several lists are grouped into one
     * entity, and screening results are collapsed to the best record per entity.
     *
     * @param enabled whether records are resolved and results collapsed
     * @param decisionsFile tab-separated file reviewers' merge and split decisions are kept in;
     *     empty to keep them in memory only
     * @param pollSeconds how often to check whether a refresh changed the records
     */
    public record ResolutionProperties(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("data/resolution-decisions.tsv") String decisionsFile,
            @DefaultValue("30") @Min(1) @Max(3600) long pollSeconds) {}

    /**
     * Configuration for an individual sanctions list source.
     *
     * @param enabled whether this list is enabled for ingestion
     * @param url the URL to fetch the list from
     * @param refreshCron cron expression for scheduled refresh
     */
    public record ListProperties(boolean enabled, String url, String refreshCron) {}

    /**
     * Screening engine configuration.
     *
     * @param defaultThreshold default minimum match score (0.0–1.0)
     * @param maxResults maximum number of results to return per screening request
     * @param weightsName name recorded with every screening for the evidence weights in use; {@code
     *     standard} when {@code weights} is empty
     * @param weights evidence weights that replace the standard ones, keyed by weight name (for
     *     example {@code dob-exact: 0.5}); see {@code EvidenceWeights}
     */
    public record ScreeningProperties(
            @DecimalMin("0.0") @DecimalMax("1.0") double defaultThreshold,
            @Min(1) @Max(1000) int maxResults,
            String weightsName,
            Map<String, Double> weights) {

        /**
         * The evidence weights these settings ask for.
         *
         * @return the standard weights when none are configured, otherwise the standard ones with
         *     the configured values replaced, under {@code weightsName} ({@code custom} when unset)
         */
        public EvidenceWeights evidenceWeights() {
            if (weights == null || weights.isEmpty()) {
                return weightsName == null || weightsName.isBlank()
                        ? EvidenceWeights.standard()
                        : EvidenceWeights.of(weightsName, Map.of());
            }
            return EvidenceWeights.of(
                    weightsName == null || weightsName.isBlank() ? "custom" : weightsName, weights);
        }
    }

    /**
     * Experimental adverse media: candidate news articles about a name, kept apart from list
     * screening. Off by default because it reads an external news index.
     *
     * @param enabled whether the adverse media endpoint is on
     * @param index {@code gkg} to keep a rolling window of GDELT's 15-minute news files and search
     *     it locally, or {@code doc-api} to ask GDELT's search API for each name (rate-limited to
     *     one request every five seconds and often refused from shared cloud addresses)
     * @param lookbackDays default search window when a request does not give one
     * @param maxArticles default number of articles when a request does not give one
     * @param backfillHours with {@code gkg}, how many hours of news files to read at startup
     * @param retentionHours with {@code gkg}, how long articles are kept
     * @param includeTranslated with {@code gkg}, whether to read GDELT's machine-translated
     *     non-English files too (about 12 MB per 15 minutes, on top of 5 MB in English)
     * @param nameThreshold with {@code gkg}, the least name similarity taken as the same name
     */
    public record AdverseMediaProperties(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("gkg") String index,
            @DefaultValue("90") @Min(1) @Max(90) int lookbackDays,
            @DefaultValue("25") @Min(1) @Max(250) int maxArticles,
            @DefaultValue("6") @Min(1) @Max(168) int backfillHours,
            @DefaultValue("72") @Min(1) @Max(720) int retentionHours,
            @DefaultValue("true") boolean includeTranslated,
            @DefaultValue("0.92") @DecimalMin("0.8") @DecimalMax("1.0") double nameThreshold) {}

    /**
     * Onboarding scans ({@code POST /api/v1/onboarding/screen}).
     *
     * @param caseFile JSON-lines file every scan is appended to as a case record; empty to keep
     *     none
     * @param allowedOrigins web origins allowed to call the onboarding endpoints from a browser,
     *     such as the public dashboard's onboarding page opened with {@code ?api=}
     * @param maxHits the most hits returned per party
     */
    public record OnboardingProperties(
            @DefaultValue("data/onboarding-cases.jsonl") String caseFile,
            @DefaultValue("https://sieveaml.org") List<String> allowedOrigins,
            @DefaultValue("10") @Min(1) @Max(100) int maxHits) {}
}
