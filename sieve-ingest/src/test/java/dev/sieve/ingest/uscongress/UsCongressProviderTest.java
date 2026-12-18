package dev.sieve.ingest.uscongress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.Gender;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsCongressProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                UsCongressProviderTest.class.getResourceAsStream("/us_congress_sample.json")) {
            return UsCongressProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    private static SanctionedEntity find(String name) throws IOException {
        return sample().stream()
                .filter(e -> e.primaryName().fullName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void readsEveryMemberOnce() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities).hasSize(4);
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
    }

    @Test
    void mapsASenator() throws IOException {
        SanctionedEntity sanders = find("Bernard Sanders");

        assertThat(sanders.id()).isEqualTo("us-congress-S000033");
        assertThat(sanders.aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Bernie Sanders");
        assertThat(sanders.datesOfBirth()).containsExactly(LocalDate.of(1941, 9, 8));
        assertThat(sanders.gender()).isEqualTo(Gender.MALE);
        assertThat(sanders.remarks())
                .isEqualTo(
                        "US Senator for VT; party: Independent; term from 2025-01-03 to 2031-01-03");
        assertThat(sanders.programs().get(0).code()).isEqualTo("US-SENATE");
    }

    @Test
    void mapsARepresentative() throws IOException {
        SanctionedEntity pelosi = find("Nancy Pelosi");

        assertThat(pelosi.remarks())
                .startsWith("Member of the US House of Representatives, CA district 11");
        assertThat(pelosi.programs().get(0).code()).isEqualTo("US-HOUSE");
        assertThat(pelosi.gender()).isEqualTo(Gender.FEMALE);
    }

    @Test
    void addsTheMiddleName() throws IOException {
        assertThat(find("Amy Klobuchar").aliases())
                .extracting(NameInfo::fullName)
                .containsExactly("Amy Jean Klobuchar");
    }

    @Test
    void failsOnAnEmptyFile() {
        assertThatThrownBy(() -> UsCongressProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
