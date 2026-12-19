package dev.sieve.ingest.geotlist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class GeOtkhozoriaTatunashviliProviderTest {

    private static final GeOtkhozoriaTatunashviliProvider PROVIDER =
            new GeOtkhozoriaTatunashviliProvider(
                    URI.create("http://localhost/document/view/4234552"),
                    HttpClient.newHttpClient());

    // Ten of the 33 rows of the real annex (fetched 2026-12-19); the case columns, which name
    // victims, are emptied.
    private static List<SanctionedEntity> sample() throws Exception {
        try (InputStream in =
                GeOtkhozoriaTatunashviliProviderTest.class.getResourceAsStream(
                        "/ge_ot_list_sample.html")) {
            return PROVIDER.parseResponse(in.readAllBytes());
        }
    }

    private static SanctionedEntity named(String name) throws Exception {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadEveryPersonWhenAnnexIsPresent() throws Exception {
        List<SanctionedEntity> all = sample();

        assertThat(all).hasSize(10);
        assertThat(all).extracting(SanctionedEntity::id).doesNotHaveDuplicates();
        assertThat(all)
                .allSatisfy(
                        e -> {
                            assertThat(e.id()).startsWith("ge-otl-");
                            assertThat(e.listSource())
                                    .isEqualTo(ListSource.GE_OTKHOZORIA_TATUNASHVILI);
                            assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
                            assertThat(e.primaryName().script()).isEqualTo(ScriptType.OTHER);
                            assertThat(e.topics())
                                    .containsExactlyInAnyOrder(RiskTopic.CRIME, RiskTopic.WANTED);
                        });
    }

    @Test
    void shouldMapPersonWhenNameHasPatronymic() throws Exception {
        SanctionedEntity e = named("სლავიკ სვიატოსლავის ძე ბადია");

        assertThat(e.primaryName().givenName()).isEqualTo("სლავიკ");
        assertThat(e.primaryName().familyName()).isEqualTo("ბადია");
        assertThat(e.gender()).isEqualTo(Gender.MALE);
        assertThat(e.datesOfBirth()).containsExactly(LocalDate.of(1963, 3, 6));
        assertThat(e.remarks())
                .isEqualTo("Status: ბრალდებული ძებნილი; Otkhozoria-Tatunashvili list, no. 4");
        assertThat(e.addresses()).isEmpty();
        assertThat(named("როზა ჯოჯოს ასული მირცხულავა").gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void shouldKeepYearInRemarksWhenOnlyYearOfBirthIsGiven() throws Exception {
        SanctionedEntity e = named("აფრიკან ბგანბა");

        assertThat(e.datesOfBirth()).isEmpty();
        assertThat(e.remarks())
                .isEqualTo(
                        "Year of birth: 1976; Status: ძებნილი ინტერპოლით 23.11.2006 წლიდან;"
                                + " Otkhozoria-Tatunashvili list, no. 23");
    }

    @Test
    void shouldReadAliasesWhenNameHasOtherNames() throws Exception {
        assertThat(named("ციბრონა ახალაია").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("ეკა ახალაია");
        assertThat(named("ზაურ ცეცხლაძე").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("მიხეილ თარბა");
        assertThat(named("რამჩიკ ედიკას ძე ფუხაევი").remarks())
                .startsWith("Status: მსჯავრდებული ძებნილი;");
    }

    @Test
    void shouldFailWhenPageHasNoAnnex() {
        assertThatThrownBy(
                        () ->
                                PROVIDER.parseResponse(
                                        "<html><table><tr><td>339</td></tr></table></html>"
                                                .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class);
    }
}
