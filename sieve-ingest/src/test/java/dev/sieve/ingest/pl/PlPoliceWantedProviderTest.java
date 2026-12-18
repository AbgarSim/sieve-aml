package dev.sieve.ingest.pl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlPoliceWantedProviderTest {

    // Six person cards and the page links of the real list (read 2026-12-18).
    private static String page() throws Exception {
        try (InputStream in =
                PlPoliceWantedProviderTest.class.getResourceAsStream(
                        "/pl_police_wanted_sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shouldFindLastPage() throws Exception {
        assertThat(PlPoliceWantedProvider.lastPage(page())).isEqualTo(1698);
    }

    @Test
    void shouldReadCardsOnce() throws Exception {
        List<SanctionedEntity> all = PlPoliceWantedProvider.parse(List.of(page(), page()));
        assertThat(all).hasSize(6);
        SanctionedEntity e = all.get(0);
        assertThat(e.id()).isEqualTo("pl-wanted-49235007355151");
        assertThat(e.listSource()).isEqualTo(ListSource.PL_POLICE_WANTED);
        assertThat(e.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(e.primaryName().fullName()).isEqualTo("ABDUKHOLIQOV HOJIAKBAR");
        assertThat(e.primaryName().familyName()).isEqualTo("ABDUKHOLIQOV");
        assertThat(e.primaryName().givenName()).isEqualTo("HOJIAKBAR");
        assertThat(e.remarks()).contains("/pos/form/r49235007355151,ABDUKHOLIQOV-HOJIAKBAR.html");
        assertThat(e.topics()).containsExactly(RiskTopic.WANTED);
    }

    @Test
    void shouldReadNickname() throws Exception {
        SanctionedEntity e = PlPoliceWantedProvider.parse(List.of(page())).get(5);
        assertThat(e.primaryName().fullName()).isEqualTo("ĆEMANOVIĆ SEAD");
        assertThat(e.aliases()).extracting(NameInfo::fullName).containsExactly("STASIEK");
        assertThat(e.aliases().get(0).strength()).isEqualTo(NameStrength.WEAK);
    }

    @Test
    void shouldFailWithoutCards() {
        assertThatThrownBy(() -> PlPoliceWantedProvider.parse(List.of("<html></html>")))
                .isInstanceOf(ListIngestionException.class);
    }
}
