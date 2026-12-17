package dev.sieve.ingest.ukpsc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.Relation;
import dev.sieve.core.model.RelationType;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.SanctionsProgram;
import dev.sieve.ingest.ListMetadata;
import dev.sieve.ingest.ListProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class UkPscLinkedProviderTest {

    private static final URI PSC_PAGE = URI.create("https://ch.test/en_pscdata.html");
    private static final URI COMPANY_PAGE = URI.create("https://ch.test/en_output.html");
    private static final String PSC_FILE =
            "persons-with-significant-control-snapshot-2026-12-16.zip";
    private static final String COMPANY_FILE = "BasicCompanyDataAsOneFile-2026-12-01.zip";

    @Test
    void shouldListLiveUkCompaniesControlledByListedParties() throws Exception {
        UkPscLinkedProvider provider = provider(PscTestData.register());

        List<SanctionedEntity> result = provider.fetch();

        // the dissolved company (not in the company data) and the listed one are left out
        assertThat(result)
                .extracting(SanctionedEntity::id)
                .containsExactlyInAnyOrder(
                        "ukpsc-11111111", "ukpsc-66666666", "ukpsc-77777777", "ukpsc-88888888");
        SanctionedEntity capital = byId(result, "ukpsc-11111111");
        assertThat(capital.listSource()).isEqualTo(ListSource.UK_PSC_LINKED);
        assertThat(capital.primaryName().fullName()).isEqualTo("PETROVSKY CAPITAL LIMITED");
        assertThat(capital.aliases())
                .extracting(n -> n.fullName())
                .containsExactly("OLD PCL LIMITED");
        assertThat(capital.topics()).containsExactly(RiskTopic.SANCTION_LINKED);
        assertThat(capital.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("UK HMT 50% rule");
        assertThat(capital.relations())
                .extracting(Relation::type, Relation::targetId, Relation::sharePercentage)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                RelationType.LINKED, "uk-RUS9001", 75.0));
        assertThat(capital.remarks())
                .contains("Controlled by PETROVSKY, Ivan Sergeyevich, listed on UK HMT under RUS")
                .contains("matched by name and date of birth")
                .contains("75% or more of shares")
                .contains(UkPscLinkedProvider.COMPANY_PAGE + "11111111")
                // the register's personal details of the owner are not copied
                .doesNotContain("Cyprus")
                .doesNotContain("Russian");
        assertThat(capital.identifiers()).extracting(i -> i.value()).containsExactly("11111111");
        assertThat(capital.addresses().get(0).fullAddress())
                .isEqualTo("1, HIGH STREET, LONDON, EC1A 1AA, UNITED KINGDOM");
        // listed from the later of notification and designation
        assertThat(capital.listedDate()).isEqualTo(Instant.parse("2022-03-15T00:00:00Z"));

        SanctionedEntity retail = byId(result, "ukpsc-77777777");
        assertThat(retail.relations())
                .extracting(Relation::targetId)
                .containsExactly("ukpsc-66666666");
        assertThat(retail.programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("UK HMT 50% rule");
        assertThat(retail.remarks()).contains("itself controlled by a listed party");

        assertThat(provider.owners())
                .singleElement()
                .satisfies(
                        c -> {
                            assertThat(c.companyNumber()).isEqualTo("00123456");
                            assertThat(c.listedRecords()).containsExactly("UK_HMT/uk-RUS9003");
                            assertThat(c.owners()).hasSize(3);
                        });

        assertThat(byId(result, "ukpsc-88888888").programs())
                .extracting(SanctionsProgram::code)
                .containsExactly("OFAC SDN 50% rule");
    }

    @Test
    void shouldGoOnWithoutAListThatFails() throws Exception {
        UkPscLinkedProvider provider =
                provider(
                        PscTestData.register(),
                        List.of(new Fixed(ListSource.UK_HMT), new Failing(ListSource.OFAC_SDN)));

        // the company only the OFAC-listed company controls is missing; the rest are found
        assertThat(provider.fetch())
                .extracting(SanctionedEntity::id)
                .containsExactlyInAnyOrder("ukpsc-11111111", "ukpsc-66666666", "ukpsc-77777777");
    }

    @Test
    void shouldFailWhenEveryListFails() throws Exception {
        UkPscLinkedProvider provider =
                provider(PscTestData.register(), List.of(new Failing(ListSource.UK_HMT)));

        assertThatThrownBy(provider::fetch).isInstanceOf(ListIngestionException.class);
    }

    @Test
    void shouldFailWhenNoCompanyIsFound() throws Exception {
        UkPscLinkedProvider provider =
                provider(List.of(PscTestData.register().get(1), PscTestData.register().get(2)));

        assertThatThrownBy(provider::fetch).isInstanceOf(ListIngestionException.class);
    }

    private static SanctionedEntity byId(List<SanctionedEntity> entities, String id) {
        return entities.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    private static UkPscLinkedProvider provider(List<String> register) throws Exception {
        return provider(
                register, List.of(new Fixed(ListSource.UK_HMT), new Fixed(ListSource.OFAC_SDN)));
    }

    @SuppressWarnings("unchecked")
    private static UkPscLinkedProvider provider(List<String> register, List<ListProvider> lists)
            throws Exception {
        byte[] pscZip =
                zip("snapshot.txt", String.join("\n", register).getBytes(StandardCharsets.UTF_8));
        byte[] companyZip =
                zip("companies.csv", PscTestData.companies().getBytes(StandardCharsets.UTF_8));
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(
                        invocation -> {
                            HttpRequest request = invocation.getArgument(0);
                            String url = request.uri().toString();
                            if (url.equals(PSC_PAGE.toString())) {
                                String page = "<a href=\"" + PSC_FILE + "\">" + PSC_FILE + "</a>";
                                return response(page.getBytes(StandardCharsets.UTF_8));
                            }
                            if (url.equals(COMPANY_PAGE.toString())) {
                                return response(
                                        ("<a href=\"" + COMPANY_FILE + "\">x</a>")
                                                .getBytes(StandardCharsets.UTF_8));
                            }
                            if (url.equals("https://ch.test/" + PSC_FILE)) {
                                return response(new ByteArrayInputStream(pscZip));
                            }
                            if (url.equals("https://ch.test/" + COMPANY_FILE)) {
                                return response(new ByteArrayInputStream(companyZip));
                            }
                            throw new AssertionError("unexpected request " + url);
                        });
        return new UkPscLinkedProvider(PSC_PAGE, COMPANY_PAGE, lists, client);
    }

    /** A list whose fetch fails. */
    private record Failing(ListSource source) implements ListProvider {
        @Override
        public ListMetadata metadata() {
            return null;
        }

        @Override
        public List<SanctionedEntity> fetch() throws ListIngestionException {
            throw new ListIngestionException("down", source);
        }

        @Override
        public boolean hasUpdates(ListMetadata previousMetadata) {
            return false;
        }
    }

    /** A list that returns the test parties of its own source. */
    private record Fixed(ListSource source) implements ListProvider {
        @Override
        public ListMetadata metadata() {
            return null;
        }

        @Override
        public List<SanctionedEntity> fetch() {
            return PscTestData.listed().stream().filter(e -> e.listSource() == source).toList();
        }

        @Override
        public boolean hasUpdates(ListMetadata previousMetadata) {
            return false;
        }
    }

    /** A response whose body is the given bytes or stream. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static HttpResponse response(Object body) {
        HttpResponse response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (a, b) -> true));
        return response;
    }

    private static byte[] zip(String name, byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
