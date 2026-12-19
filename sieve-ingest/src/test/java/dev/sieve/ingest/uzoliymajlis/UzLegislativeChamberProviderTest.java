package dev.sieve.ingest.uzoliymajlis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class UzLegislativeChamberProviderTest {

    private static List<SanctionedEntity> sample() throws IOException {
        try (InputStream in =
                UzLegislativeChamberProviderTest.class.getResourceAsStream(
                        "/uz_legislative_chamber_sample.json")) {
            return UzLegislativeChamberProvider.parse(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void shouldReadEveryDeputyWhenTheListIsParsed() throws IOException {
        List<SanctionedEntity> entities = sample();

        assertThat(entities)
                .extracting(SanctionedEntity::id)
                .containsExactly("uz-lc-238", "uz-lc-116", "uz-lc-168", "uz-lc-274", "uz-lc-183");
        assertThat(entities).allSatisfy(e -> assertThat(e.topics()).containsExactly(RiskTopic.PEP));
        assertThat(entities).allSatisfy(e -> assertThat(e.nationalities()).containsExactly("UZ"));
    }

    @Test
    void shouldMapADeputyWhenElectedInADistrict() throws IOException {
        SanctionedEntity m = sample().get(1);

        assertThat(m.primaryName().fullName()).isEqualTo("Oydin Utamuradovna Abdullayeva");
        assertThat(m.primaryName().givenName()).isEqualTo("Oydin");
        assertThat(m.primaryName().familyName()).isEqualTo("Abdullayeva");
        assertThat(m.primaryName().middleName()).isEqualTo("Utamuradovna");
        assertThat(m.remarks())
                .startsWith("Deputy of the Legislative Chamber of the Oliy Majlis (Uzbekistan); ")
                .contains("; faction: O‘zbekiston «Adolat» sotsial-demokratik partiyasining")
                .endsWith("; district: 72 - Toshkent shahar saylov okrugi");
        assertThat(m.images())
                .singleElement()
                .satisfies(
                        i ->
                                assertThat(i.url())
                                        .isEqualTo(
                                                "https://parliament.gov.uz/media/deputy/"
                                                        + "41_KWcOeeD.jpg"));
    }

    @Test
    void shouldKeepThePostWhenFactionAndCommitteeAreMissing() throws IOException {
        SanctionedEntity m = sample().get(2);

        assertThat(m.primaryName().fullName()).isEqualTo("Nuriddin Mo'ydinxonovich Ismoilov");
        assertThat(m.remarks())
                .isEqualTo(
                        "Deputy of the Legislative Chamber of the Oliy Majlis (Uzbekistan);"
                                + " O'zbekiston Respublikasi Oliy Majlisi Qonunchilik palatasining"
                                + " Spikeri");
    }

    @Test
    void shouldFailWhenTheListIsEmpty() {
        assertThatThrownBy(
                        () -> UzLegislativeChamberProvider.parse(new ObjectMapper().readTree("[]")))
                .isInstanceOf(ListIngestionException.class);
    }
}
