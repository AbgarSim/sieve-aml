package dev.sieve.server.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.server.audit.ScreeningAuditRecorder;
import dev.sieve.server.config.OnboardingConfiguration;
import dev.sieve.server.config.OnboardingCorsConfiguration;
import dev.sieve.server.config.SieveProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(OnboardingController.class)
@Import({
    OnboardingConfiguration.class,
    OnboardingCorsConfiguration.class,
    OnboardingControllerTest.Beans.class
})
class OnboardingControllerTest {

    @TempDir static Path dir;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private ScreeningAuditRecorder auditRecorder;

    @TestConfiguration
    static class Beans {
        @Bean
        SieveProperties sieveProperties() {
            return new SieveProperties(
                    Map.of(),
                    new SieveProperties.ScreeningProperties(0.85, 50, null, null),
                    null,
                    new SieveProperties.OnboardingProperties(
                            dir.resolve("cases.jsonl").toString(),
                            List.of("https://sieveaml.org"),
                            10),
                    new SieveProperties.ResolutionProperties(false, "", 30),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        @Bean
        MatchEngine matchEngine() {
            return new CompositeMatchEngine(
                    List.of(new ExactMatchEngine(), new FuzzyMatchEngine()));
        }

        @Bean
        EntityIndex entityIndex() {
            EntityIndex index = new InMemoryEntityIndex();
            NameInfo name =
                    new NameInfo(
                            "Ivan Petrov",
                            null,
                            null,
                            null,
                            null,
                            NameType.PRIMARY,
                            NameStrength.STRONG,
                            ScriptType.LATIN);
            index.add(
                    new SanctionedEntity(
                            "p1",
                            EntityType.INDIVIDUAL,
                            ListSource.OFAC_SDN,
                            name,
                            null,
                            null,
                            List.of(
                                    new Identifier(
                                            IdentifierType.PASSPORT, "AB123456", "RU", null)),
                            List.of("RU"),
                            null,
                            List.of(LocalDate.of(1970, 5, 12)),
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            Instant.now(),
                            null,
                            null,
                            null));
            return index;
        }
    }

    @Test
    void shouldReturnAMatchWithReasonsAndStoreTheCase() throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/onboarding/screen")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"customer": {"type": "person", "name": "Ivan Petrov",
                                                  "dateOfBirth": "1970-05-12"},
                                                 "relatedParties": [{"role": "director", "name": "Zebulon Quartermaine"}],
                                                 "wallets": ["0x0000000000000000000000000000000000000001"]}
                                                """))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.verdict").value("match"))
                        .andExpect(jsonPath("$.parties[0].party.role").value("customer"))
                        .andExpect(jsonPath("$.parties[0].hits[0].key").value("OFAC_SDN/p1"))
                        .andExpect(jsonPath("$.parties[0].hits[0].strong").value(true))
                        .andExpect(jsonPath("$.parties[0].hits[0].topics[0]").value("SANCTION"))
                        .andExpect(jsonPath("$.parties[1].party.role").value("director"))
                        .andExpect(jsonPath("$.parties[1].verdict").value("clear"))
                        .andExpect(jsonPath("$.parties[2].party.role").value("wallet"))
                        .andExpect(
                                jsonPath("$.reasons[0]")
                                        .value(
                                                "Customer Ivan Petrov: Name and date of birth agree with the record on OFAC SDN"))
                        .andExpect(jsonPath("$.dataset.records").value(1))
                        .andReturn();

        String caseId =
                mapper.readTree(res.getResponse().getContentAsString()).path("caseId").asText();
        assertThat(Files.readAllLines(dir.resolve("cases.jsonl")))
                .anyMatch(l -> l.contains(caseId));
        mockMvc.perform(get("/api/v1/onboarding/cases/" + caseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request.customer.name").value("Ivan Petrov"))
                .andExpect(jsonPath("$.result.verdict").value("match"));
    }

    @Test
    void shouldStoreTheScanInTheAuditTrailAndKeepItsIdOnTheCase() throws Exception {
        UUID auditId = UUID.randomUUID();
        when(auditRecorder.recordResult(
                        eq("ONBOARDING"),
                        argThat(c -> "kyc-bot".equals(c.actor()) && "CUST-9".equals(c.reference())),
                        eq("Ivan Petrov"),
                        any(),
                        anyDouble(),
                        eq("MATCH"),
                        eq(1),
                        any(),
                        any(),
                        anyLong()))
                .thenReturn(Optional.of(auditId));

        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/onboarding/screen")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .header("X-Sieve-Actor", "kyc-bot")
                                        .header("X-Sieve-Reference", "CUST-9")
                                        .content(
                                                """
                                                {"customer": {"name": "Ivan Petrov", "dateOfBirth": "1970-05-12"}}
                                                """))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.auditId").value(auditId.toString()))
                        .andReturn();

        String caseId =
                mapper.readTree(res.getResponse().getContentAsString()).path("caseId").asText();
        mockMvc.perform(get("/api/v1/onboarding/cases/" + caseId))
                .andExpect(jsonPath("$.result.auditId").value(auditId.toString()));
    }

    @Test
    void shouldReturn404ForAnUnknownCase() throws Exception {
        mockMvc.perform(get("/api/v1/onboarding/cases/nope")).andExpect(status().isNotFound());
    }

    @Test
    void shouldReturn400ForAnUnreadableDateOfBirth() throws Exception {
        mockMvc.perform(
                        post("/api/v1/onboarding/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"customer\": {\"name\": \"Ivan Petrov\", \"dateOfBirth\": \"May 1970\"}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn400WithoutACustomerName() throws Exception {
        mockMvc.perform(
                        post("/api/v1/onboarding/screen")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customer\": {\"name\": \"\"}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldAllowTheDashboardOriginToCallFromABrowser() throws Exception {
        mockMvc.perform(
                        options("/api/v1/onboarding/screen")
                                .header("Origin", "https://sieveaml.org")
                                .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://sieveaml.org"));
    }
}
