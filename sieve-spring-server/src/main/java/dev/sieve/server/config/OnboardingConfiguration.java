package dev.sieve.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.ingest.ukpsc.CompaniesHouseOwnerLookup;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.store.onboarding.OnboardingApi;
import dev.sieve.store.onboarding.OnboardingCaseStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The customer onboarding scan and its case file. */
@Configuration
public class OnboardingConfiguration {

    /**
     * Creates the case file.
     *
     * @param properties where cases are kept; an empty case file keeps none
     * @param objectMapper writes the cases
     * @return the store
     */
    @Bean
    public OnboardingCaseStore onboardingCaseStore(
            SieveProperties properties, ObjectMapper objectMapper) {
        return new OnboardingCaseStore(
                properties.onboarding() == null ? null : properties.onboarding().caseFile(),
                objectMapper);
    }

    /**
     * Creates the scan.
     *
     * @param matchEngine scores names
     * @param entityIndex the loaded records
     * @param properties the default threshold and the most hits per party
     * @param cases the case file
     * @param auditRecorder stores each scan in the audit trail; registered owners of a UK company
     *     are looked up when SIEVE_COMPANIES_HOUSE_API_KEY is set
     * @return the scan
     */
    @Bean
    public OnboardingApi onboardingApi(
            MatchEngine matchEngine,
            EntityIndex entityIndex,
            SieveProperties properties,
            OnboardingCaseStore cases,
            ScreeningAuditRecorder auditRecorder) {
        return new OnboardingApi(
                matchEngine,
                entityIndex,
                properties.screening().defaultThreshold(),
                properties.onboarding() == null ? 10 : properties.onboarding().maxHits(),
                cases,
                auditRecorder,
                CompaniesHouseOwnerLookup.fromEnvironment()
                        .<OnboardingApi.OwnerSource>map(lookup -> lookup::owners)
                        .orElse(null));
    }
}
