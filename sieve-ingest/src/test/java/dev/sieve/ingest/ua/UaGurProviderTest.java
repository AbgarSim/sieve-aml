package dev.sieve.ingest.ua;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.Identifier;
import dev.sieve.core.model.IdentifierType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.RiskTopic;
import dev.sieve.core.model.SanctionedEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class UaGurProviderTest {

    // Fixtures are the first cards of real list pages, saved on 2026-12-17.
    private static String page(String name) throws IOException {
        try (InputStream in =
                UaGurProviderTest.class.getResourceAsStream("/ua_gur/" + name + ".html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static UaGurProvider.Section section(String path) {
        return UaGurProvider.SECTIONS.stream()
                .filter(s -> s.path().equals(path))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void shouldReadTheLastPageNumber() throws Exception {
        assertThat(UaGurProvider.lastPage(page("transport_shadow-fleet"))).isEqualTo(75);
    }

    @Test
    void shouldReadVesselsWithImoFlagAndType() throws Exception {
        List<UaGurProvider.Card> cards =
                UaGurProvider.cards(
                        section("transport/shadow-fleet"), page("transport_shadow-fleet"));

        assertThat(cards).hasSize(2);
        SanctionedEntity ship = UaGurProvider.build(cards).get(0);
        assertThat(ship.id()).isEqualTo("ua-gur-imo-9258167");
        assertThat(ship.listSource()).isEqualTo(ListSource.UA_GUR);
        assertThat(ship.entityType()).isEqualTo(EntityType.VESSEL);
        assertThat(ship.primaryName().fullName()).isEqualTo("AKAR WEST");
        assertThat(ship.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(tuple(IdentifierType.IMO_NUMBER, "9258167"));
        assertThat(ship.vessel().flag()).isEqualTo("Cameroon");
        assertThat(ship.vessel().type()).isEqualTo("Crude oil tanker");
        assertThat(ship.topics()).containsExactly(RiskTopic.SANCTION_LINKED);
        assertThat(ship.remarks()).startsWith("Shadow fleet. Category:");
    }

    @Test
    void shouldJoinAVesselListedInTwoSections() throws Exception {
        List<UaGurProvider.Card> cards = new ArrayList<>();
        UaGurProvider.Card shadow =
                UaGurProvider.cards(
                                section("transport/shadow-fleet"), page("transport_shadow-fleet"))
                        .get(0);
        cards.add(shadow);
        cards.add(
                new UaGurProvider.Card(
                        section("transport/ships"),
                        "1",
                        shadow.name(),
                        shadow.fields(),
                        null,
                        null));

        List<SanctionedEntity> entities = UaGurProvider.build(cards);

        assertThat(entities).singleElement();
        assertThat(entities.get(0).programs()).hasSize(2);
    }

    @Test
    void shouldReadShipMastersWithBirthDateCitizenshipAndTaxNumber() throws Exception {
        List<UaGurProvider.Card> cards =
                UaGurProvider.cards(section("transport/captains"), page("transport_captains"));

        assertThat(cards).hasSize(2);
        SanctionedEntity master = UaGurProvider.build(cards).get(0);
        assertThat(master.id()).isEqualTo("ua-gur-p35996");
        assertThat(master.entityType()).isEqualTo(EntityType.INDIVIDUAL);
        assertThat(master.primaryName().fullName()).isEqualTo("GRINIK Igor");
        assertThat(master.datesOfBirth()).containsExactly(LocalDate.of(1991, 10, 25));
        assertThat(master.citizenships()).containsExactly("russian federation");
        assertThat(master.identifiers())
                .singleElement()
                .satisfies(
                        id -> {
                            assertThat(id.type()).isEqualTo(IdentifierType.TAX_ID);
                            assertThat(id.value()).isEqualTo("231519007491");
                        });
        assertThat(master.remarks()).contains("Master of the vessel: FEDOR");
    }

    @Test
    void shouldReadCompaniesWithRegistrationAndTaxNumbers() throws Exception {
        SanctionedEntity company =
                UaGurProvider.build(
                                UaGurProvider.cards(
                                        section("components/companies"),
                                        page("components_companies")))
                        .get(0);

        assertThat(company.id()).isEqualTo("ua-gur-c16687");
        assertThat(company.entityType()).isEqualTo(EntityType.ENTITY);
        assertThat(company.primaryName().fullName())
                .isEqualTo("LIMITED LIABILITY COMPANY BUREAU 1440");
        assertThat(company.identifiers())
                .extracting(Identifier::type, Identifier::value)
                .containsExactly(
                        tuple(IdentifierType.REGISTRATION_NUMBER, "1207700466588"),
                        tuple(IdentifierType.TAX_ID, "7707446530"));
        assertThat(company.remarks()).contains("russian aerospace company");
    }

    @Test
    void shouldSplitTheCombinedRostecNumbers() throws Exception {
        SanctionedEntity company =
                UaGurProvider.build(UaGurProvider.cards(section("rostec"), page("rostec"))).get(0);

        assertThat(company.identifiers())
                .extracting(Identifier::value)
                .containsExactly("1026600784011", "6607000556");
    }

    @Test
    void shouldReadPeopleCardsWithRole() throws Exception {
        SanctionedEntity person =
                UaGurProvider.build(UaGurProvider.cards(section("executives"), page("executives")))
                        .get(0);

        assertThat(person.id()).isEqualTo("ua-gur-p880");
        assertThat(person.primaryName().fullName()).isEqualTo("PUTIN vladimir vladimirovich");
        assertThat(person.remarks())
                .isEqualTo("Managers of war. chairman of the military-industrial commission");
    }

    @Test
    void shouldMarkKidnappersOfChildrenAsCrime() throws Exception {
        SanctionedEntity person =
                UaGurProvider.build(
                                UaGurProvider.cards(
                                        section("kidnappers/persons"), page("kidnappers_persons")))
                        .get(0);

        assertThat(person.primaryName().fullName()).isEqualTo("ORLOV Artur Valerevich");
        assertThat(person.topics())
                .containsExactlyInAnyOrder(RiskTopic.SANCTION_LINKED, RiskTopic.CRIME);
        assertThat(person.remarks()).contains("Executors").contains("abduction");
    }
}
