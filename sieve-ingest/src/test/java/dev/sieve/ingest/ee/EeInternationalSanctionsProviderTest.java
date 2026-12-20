package dev.sieve.ingest.ee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class EeInternationalSanctionsProviderTest {

    // The three pages of subjects, read in the browser on 2026-12-19 and trimmed to a few
    // subjects each; the live pages listed 273, 160 and 4 subjects.
    private static final String SITE = "http://localhost";
    private static final List<String> FILES =
            List.of(
                    "/ee_sanctions_belarus_sample.html",
                    "/ee_sanctions_human_rights_sample.html",
                    "/ee_sanctions_security_sample.html");
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byName;
    private static List<HttpRequest> requests;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void fetchSample() throws Exception {
        Map<String, HttpResponse<byte[]>> answers = new HashMap<>();
        for (int i = 0; i < FILES.size(); i++) {
            answers.put(
                    SITE + EeInternationalSanctionsProvider.PAGES.get(i).path(),
                    response(200, resource(FILES.get(i))));
        }
        HttpClient client = mock(HttpClient.class);
        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        when(client.send(captor.capture(), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        call ->
                                answers.getOrDefault(
                                        call.getArgument(0, HttpRequest.class).uri().toString(),
                                        response(404, new byte[0])));
        entities = new EeInternationalSanctionsProvider(URI.create(SITE), client).fetch();
        requests = captor.getAllValues();
        byName =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.primaryName().fullName(), Function.identity()));
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status, byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static byte[] resource(String name) throws Exception {
        try (InputStream in =
                EeInternationalSanctionsProviderTest.class.getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    private static List<String> aliases(String name) {
        return byName.get(name).aliases().stream().map(NameInfo::fullName).toList();
    }

    @Test
    void shouldReadEverySubjectOfTheThreePages() {
        assertThat(requests).hasSize(3);
        assertThat(requests)
                .allSatisfy(
                        r ->
                                assertThat(r.headers().firstValue("User-Agent"))
                                        .hasValue("sieve-aml/1.0"));
        assertThat(entities).hasSize(7 + 12 + 4);
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).matches("ee-mfa-[0-9a-f]{12}");
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.EE_INTERNATIONAL_SANCTIONS);
                            assertThat(e.topics()).containsExactly(RiskTopic.SANCTION);
                        })
                .extracting(SanctionedEntity::id)
                .doesNotHaveDuplicates();
    }

    @Test
    void shouldReadBelarusListItemWithCyrillicSpellings() {
        SanctionedEntity lukashenko = byName.get("Alexander Grigoryevich LUKASHENKO");

        assertThat(lukashenko.primaryName().givenName()).isEqualTo("Alexander Grigoryevich");
        assertThat(lukashenko.primaryName().familyName()).isEqualTo("LUKASHENKO");
        assertThat(lukashenko.aliases())
                .extracting(NameInfo::fullName, NameInfo::script)
                .containsExactly(
                        tuple("Аляксандр Рыгоравiч ЛУКАШЭНКА", ScriptType.CYRILLIC),
                        tuple("Александр Григорьевич ЛУКАШЕНКО", ScriptType.CYRILLIC));
        assertThat(lukashenko.programs())
                .extracting(SanctionsProgram::code, SanctionsProgram::name)
                .containsExactly(
                        tuple(
                                "EE-BELARUS",
                                "The sanctions of the Government of the Republic in view of the"
                                        + " situation in Belarus"));
        assertThat(lukashenko.remarks()).startsWith("Prohibition on entry to Estonia\n");
        assertThat(lukashenko.listingReasons()).isEmpty();
    }

    @Test
    void shouldSplitCommaSeparatedCyrillicSpellingsAndDropAlso() {
        assertThat(aliases("Maxim RYZHENKOV"))
                .containsExactly("РЫЖАНКОЎ Максім Уладзіміравіч", "РЫЖЕНКОВ Максим Владимирович");
        assertThat(aliases("Alla BODAK"))
                .containsExactly("БОДАК Ала Мiкалаеўна", "БОДАК Алла Николаевна");
        assertThat(aliases("Gulbakhor ISMAILOVA")).containsExactly("Ismailova GULBAKHOR");
        assertThat(byName.get("Leonid Jouravski").primaryName().familyName()).isNull();
    }

    @Test
    void shouldTurnSpellingInsideNameIntoAlias() {
        assertThat(aliases("Hryhory Yuryevich AZARONAK"))
                .containsExactly("Grigory Yuryevich AZARONAK", "АЗАРЁНОК Григорий Юрьевич");
    }

    @Test
    void shouldReadNumberedHumanRightsSubjectsWithTheirDirective() {
        SanctionedEntity alaudinov = byName.get("ALAUDINOV, Apti Kharonovich");

        assertThat(alaudinov.primaryName().familyName()).isEqualTo("ALAUDINOV");
        assertThat(alaudinov.primaryName().givenName()).isEqualTo("Apti Kharonovich");
        assertThat(aliases("ALAUDINOV, Apti Kharonovich"))
                .containsExactly("ALAUDINOV, Apt Aaronovitch", "ALAUDINOV, Apty");
        assertThat(alaudinov.listingReasons())
                .containsExactly(
                        "Directive of the Minister of Foreign Affairs of 9 June 2023 No 70");
        assertThat(byName.get("IVANISHVILI, Bidzina").listingReasons())
                .containsExactly(
                        "Directive of the Minister of Foreign Affairs of 2 December 2024 No 142,"
                                + " directive of the Minister of Foreign Affairs of 13 December 2024"
                                + " No 149, and directive of the Minister of Foreign Affairs of 20"
                                + " December 2024 No 151");
        assertThat(byName.get("GUDUSHAURI, Aluda").listingReasons())
                .containsExactly(
                        "Directive of the Minister of Foreign Affairs of 17 July 2025 No 74");
        assertThat(byName.get("GUDUSHAURI, Aluda").programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("EE-HUMAN-RIGHTS");
    }

    @Test
    void shouldMarkAssetFreezeForSecuritySanction() {
        SanctionedEntity kantor = byName.get("Viatcheslav Moshe KANTOR");

        assertThat(kantor.remarks())
                .isEqualTo("Funds and economic resources frozen; prohibition on entry to Estonia");
        assertThat(kantor.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("EE-RUSSIA-UKRAINE");
    }

    @Test
    void shouldFailWhenPageListsNoSubjects() {
        assertThatThrownBy(
                        () ->
                                new EeInternationalSanctionsProvider(
                                                URI.create(SITE), HttpClient.newHttpClient())
                                        .parseResponse("<html></html>".getBytes()))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no subjects");
    }
}
