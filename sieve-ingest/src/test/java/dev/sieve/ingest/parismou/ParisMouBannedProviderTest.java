package dev.sieve.ingest.parismou;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.ListIngestionException;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ParisMouBannedProviderTest {

    // Eleven of the 488 banning orders the service returned on 2026-12-19 (148 validated, 340
    // lifted), with the flag, country and status objects cut to the fields the provider reads.
    private static List<SanctionedEntity> entities;
    private static Map<String, SanctionedEntity> byImo;

    @BeforeAll
    static void parseSample() throws Exception {
        byte[] json;
        try (InputStream in =
                ParisMouBannedProviderTest.class.getResourceAsStream(
                        "/paris_mou_banned_sample.json")) {
            json = in.readAllBytes();
        }
        entities = provider().parseResponse(json);
        byImo =
                entities.stream()
                        .collect(
                                Collectors.toMap(
                                        e -> e.identifiers().get(0).value(), Function.identity()));
    }

    private static ParisMouBannedProvider provider() {
        return new ParisMouBannedProvider(
                URI.create("http://localhost/rest/ban/getBanShips.json"),
                HttpClient.newHttpClient());
    }

    @Test
    void shouldReadOneVesselForEachShipWithAValidatedBan() {
        assertThat(entities)
                .extracting(e -> e.primaryName().fullName())
                .containsExactly(
                        "FORTUNATE",
                        "SORMOVSKIY 121",
                        "RIWAL",
                        "ADOMY",
                        "SHENG LU",
                        "LOBO DE MAR",
                        "MAYKOP",
                        "TRI BOX");
        assertThat(entities)
                .allSatisfy(
                        e -> {
                            assertThat(e.entityType()).isEqualTo(EntityType.VESSEL);
                            assertThat(e.listSource()).isEqualTo(ListSource.PARIS_MOU_BANNED);
                            assertThat(e.topics()).containsExactly(RiskTopic.REGULATORY);
                            assertThat(e.id())
                                    .isEqualTo("paris-mou-" + e.identifiers().get(0).value());
                        });
    }

    @Test
    void shouldLeaveOutLiftedBans() {
        assertThat(byImo).doesNotContainKeys("9361988", "8800767");
    }

    @Test
    void shouldReadTheImoNumberFlagAndBanOfAShip() {
        SanctionedEntity ship = byImo.get("9422342");
        assertThat(ship.identifiers())
                .containsExactly(new Identifier(IdentifierType.IMO_NUMBER, "9422342", null, null));
        assertThat(ship.vessel().flag()).isEqualTo("Palau");
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Banned by Romania on 2026-12-09: Multiple detentions (first ban, minimum"
                                + " three months)");
        assertThat(ship.listedDate()).isEqualTo(Instant.parse("2026-12-09T00:00:00Z"));
        assertThat(ship.remarks())
                .isEqualTo(
                        "ISM company: Straight Shipping Co (IMO company number 6248452), I-3 Ozel"
                                + " Parsel, Istanbul Deri Organize Sanayi Bolgesi, Alsancak Sokak,"
                                + " 4, 34956, Istanbul, Turkiye");
    }

    @Test
    void shouldMergeTwoBansOfTheSameShip() {
        SanctionedEntity ship = byImo.get("8230065");
        assertThat(ship.listingReasons())
                .containsExactly(
                        "Banned by Russian Federation on 2017-07-25: Multiple detentions (second"
                                + " ban, minimum twelve months)",
                        "Banned by Russian Federation on 2017-04-19: Multiple detentions (first"
                                + " ban, minimum three months)");
        assertThat(ship.listedDate()).isEqualTo(Instant.parse("2017-04-19T00:00:00Z"));
        assertThat(ship.remarks())
                .isEqualTo(
                        "ISM company: AT Shipmanagement Co (IMO company number 5796489), Turkiye");
    }

    @Test
    void shouldReadBansWithoutOccurrenceOrIsmCompany() {
        SanctionedEntity ship = byImo.get("7333896");
        assertThat(ship.listingReasons())
                .containsExactly("Banned by Spain on 2007-03-13: No valid ISM Certification");
        assertThat(ship.remarks()).isEmpty();
        assertThat(byImo.get("9085900").listingReasons())
                .containsExactly(
                        "Banned by Portugal on 2026-07-16: Failed to call at indicated repair yard");
    }

    @Test
    void shouldFailWhenTheResponseHasNoResults() {
        assertThatThrownBy(
                        () ->
                                provider()
                                        .parseResponse(
                                                "{\"success\":false}"
                                                        .getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ListIngestionException.class)
                .hasMessageContaining("no results array");
    }
}
