package dev.sieve.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.store.StoreRequestException;
import dev.sieve.store.subjectaccess.SubjectAccess;
import dev.sieve.store.subjectaccess.SubjectAccessItem;
import dev.sieve.store.subjectaccess.SubjectAccessItems;
import dev.sieve.store.subjectaccess.SubjectAccessReport;
import dev.sieve.store.subjectaccess.SubjectAccessRequest;
import dev.sieve.store.subjectaccess.SubjectAccessResult;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SubjectAccessController.class)
class SubjectAccessControllerTest {

    private static final String TOKEN = "s3cret-token";
    private static final String AUTH = "Bearer " + TOKEN;
    private static final String BODY =
            "{\"subjectName\":\"Jane Example\",\"receivedOn\":\"2026-12-10\","
                    + "\"references\":[\"CUST-1\"],\"withhold\":[\"decision:d1\"]}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private SubjectAccess subjectAccess;
    @MockitoBean private SieveProperties properties;

    @BeforeEach
    void setUp() {
        when(properties.audit())
                .thenReturn(new SieveProperties.AuditProperties(TOKEN, 0, "0 30 4 * * *"));
    }

    private static SubjectAccessItem item() {
        return new SubjectAccessItem(
                "screening:s1",
                "SCREENING",
                "2026-11-02T09:00:00Z",
                "CUST-1",
                "Name screening of \"Jane Example\": NO_MATCH",
                Map.of("screened", "Jane Example"),
                null);
    }

    private static SubjectAccessResult result() {
        SubjectAccessReport report =
                new SubjectAccessReport(
                        "r1",
                        "2026-12-18T12:00:00Z",
                        "DRAFT",
                        "Jane Example",
                        "2026-12-10",
                        "2027-01-10",
                        "Example Bank Ltd",
                        "dpo@example.com",
                        null,
                        List.of(
                                new SubjectAccessReport.Section(
                                        "Art. 15(1)(a)", "Why we use it", "To screen.")),
                        List.of(item()));
        return new SubjectAccessResult(
                report,
                new SubjectAccessResult.Internal(
                        "a1",
                        "hash",
                        List.of("screening:s1"),
                        List.of("decision:d1"),
                        List.of(),
                        List.of(),
                        false));
    }

    @Test
    void shouldListStoredItemsWhenAskedWithTheToken() throws Exception {
        when(subjectAccess.find(any(SubjectAccessRequest.class)))
                .thenReturn(new SubjectAccessItems(List.of(item()), "2027-01-10", false));

        mockMvc.perform(
                        post("/api/v1/subject-access/items")
                                .header("Authorization", AUTH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("screening:s1"))
                .andExpect(jsonPath("$.dueBy").value("2027-01-10"));
    }

    @Test
    void shouldRefuseWithoutTheToken() throws Exception {
        mockMvc.perform(
                        post("/api/v1/subject-access/report")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isUnauthorized());
        verify(subjectAccess, never()).report(any(), any());
    }

    @Test
    void shouldReturnTheReportAndTheFirmsRecordWhenMakingAReport() throws Exception {
        when(subjectAccess.report(any(SubjectAccessRequest.class), eq("dpo-1")))
                .thenReturn(result());

        mockMvc.perform(
                        post("/api/v1/subject-access/report")
                                .header("Authorization", AUTH)
                                .header(ScreeningController.ACTOR_HEADER, "dpo-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.status").value("DRAFT"))
                .andExpect(jsonPath("$.report.data[0].id").value("screening:s1"))
                .andExpect(jsonPath("$.internal.withheld[0]").value("decision:d1"));
    }

    @Test
    void shouldReturnTheLetterWhenMarkdownIsAsked() throws Exception {
        when(subjectAccess.report(any(SubjectAccessRequest.class), any())).thenReturn(result());

        mockMvc.perform(
                        post("/api/v1/subject-access/report?format=markdown")
                                .header("Authorization", AUTH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Sieve-Report-Id", "r1"))
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andExpect(content().string(Matchers.containsString("## Why we use it")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("d1"))));
    }

    @Test
    void shouldAnswer400WhenTheServiceRefusesTheRequest() throws Exception {
        when(subjectAccess.report(any(SubjectAccessRequest.class), any()))
                .thenThrow(
                        new StoreRequestException(
                                StoreRequestException.BAD_REQUEST, "Unknown item ids: x"));

        mockMvc.perform(
                        post("/api/v1/subject-access/report")
                                .header("Authorization", AUTH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                .andExpect(status().isBadRequest());
    }
}
