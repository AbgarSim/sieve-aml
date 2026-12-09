package dev.sieve.match.onboarding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OnboardingScreenerTest {

    private static final String WALLET = "0x098B716B8Aaf21512996dC57EB0615e2383E2f96";

    private EntityIndex index;
    private OnboardingScreener screener;

    @BeforeEach
    void setUp() {
        index = new InMemoryEntityIndex();
        index.addAll(
                List.of(
                        entity(
                                "p1",
                                EntityType.INDIVIDUAL,
                                "Ivan Petrov",
                                LocalDate.of(1970, 5, 12),
                                List.of(
                                        new Identifier(
                                                IdentifierType.PASSPORT, "AB123456", "RU", null)),
                                List.of("RU")),
                        entity(
                                "c1",
                                EntityType.ENTITY,
                                "Volga Trading LLC",
                                null,
                                List.of(),
                                List.of("RU")),
                        entity(
                                "w1",
                                EntityType.CRYPTO_WALLET,
                                WALLET,
                                null,
                                List.of(
                                        new Identifier(
                                                IdentifierType.CRYPTO_ADDRESS,
                                                WALLET,
                                                null,
                                                "ETH")),
                                List.of())));
        screener =
                new OnboardingScreener(
                        new CompositeMatchEngine(
                                List.of(new ExactMatchEngine(), new FuzzyMatchEngine())));
    }

    @Test
    void shouldReturnMatchWhenNameAndDateOfBirthAgree() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Ivan Petrov", "1970-05-12", null),
                                List.of(),
                                List.of()),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(r.parties().get(0).hits().get(0).reason())
                .isEqualTo("Name and date of birth agree with the record");
        assertThat(r.reasons().get(0))
                .startsWith("Customer Ivan Petrov: Name and date of birth agree");
    }

    @Test
    void shouldReturnReviewWhenOnlyTheNameMatches() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Ivan Petrov", null, null),
                                List.of(),
                                List.of()),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(r.parties().get(0).hits().get(0).strong()).isFalse();
        assertThat(r.parties().get(0).notes())
                .anyMatch(n -> n.startsWith("No date of birth given"));
    }

    @Test
    void shouldReturnClearWhenTheDateOfBirthRulesTheNamesakeOut() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Ivan Petrov", "1990-01-02", null),
                                List.of(),
                                List.of()),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isNotEqualTo(Verdict.MATCH);
    }

    @Test
    void shouldFindARecordByIdentifierWhateverTheName() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Somebody Else", null, "ab 123-456"),
                                List.of(),
                                List.of()),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(r.parties().get(0).hits().get(0).entity().id()).isEqualTo("p1");
    }

    @Test
    void shouldNotMatchPeopleAgainstCompaniesOrTheOtherWayRound() {
        OnboardingParty company =
                new OnboardingParty(
                        "customer",
                        true,
                        "Ivan Petrov",
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
        OnboardingResult r =
                screener.screen(profile(company, List.of(), List.of()), index, 0.85, 10);

        assertThat(r.parties().get(0).hits())
                .noneMatch(h -> h.entity().entityType() == EntityType.INDIVIDUAL);
    }

    @Test
    void shouldScreenWalletsByExactAddress() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Nobody Known", "1980", null),
                                List.of(),
                                List.of(
                                        WALLET.toLowerCase(),
                                        "0x0000000000000000000000000000000000000001")),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(r.parties()).hasSize(3);
        assertThat(r.parties().get(1).verdict()).isEqualTo(Verdict.MATCH);
        assertThat(r.parties().get(2).verdict()).isEqualTo(Verdict.CLEAR);
        assertThat(r.reasons()).anyMatch(s -> s.startsWith("Wallet " + WALLET.toLowerCase()));
    }

    @Test
    void shouldMatchACompanyWhoseListedOwnersHoldHalf() {
        OnboardingParty company =
                new OnboardingParty(
                        "customer",
                        true,
                        "Harbour Freight Partners",
                        null,
                        Optional.empty(),
                        Optional.of("CY"),
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
        OnboardingParty owner =
                new OnboardingParty(
                        "owner",
                        false,
                        "Ivan Petrov",
                        null,
                        Optional.of("1970-05-12"),
                        Optional.empty(),
                        null,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(60.0));
        OnboardingResult r =
                screener.screen(profile(company, List.of(owner), List.of()), index, 0.85, 10);

        assertThat(r.verdict()).isEqualTo(Verdict.MATCH);
        assertThat(r.parties().get(0).verdict()).isEqualTo(Verdict.CLEAR);
        assertThat(r.reasons()).anyMatch(s -> s.contains("hold 60% of the company"));
    }

    @Test
    void shouldReturnClearWithAReasonWhenNothingIsFound() {
        OnboardingResult r =
                screener.screen(
                        profile(
                                person("customer", "Zebulon Quartermaine", "1980-02-03", null),
                                List.of(),
                                List.of()),
                        index,
                        0.85,
                        10);

        assertThat(r.verdict()).isEqualTo(Verdict.CLEAR);
        assertThat(r.reasons()).containsExactly("No party or wallet is on any list screened");
    }

    @Test
    void shouldRejectAnUnreadableDateOfBirth() {
        assertThatThrownBy(
                        () ->
                                screener.screen(
                                        profile(
                                                person("customer", "Ivan Petrov", "May 1970", null),
                                                List.of(),
                                                List.of()),
                                        index,
                                        0.85,
                                        10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static OnboardingProfile profile(
            OnboardingParty customer, List<OnboardingParty> related, List<String> wallets) {
        return new OnboardingProfile(customer, related, wallets);
    }

    private static OnboardingParty person(String role, String name, String dob, String id) {
        return new OnboardingParty(
                role,
                false,
                name,
                null,
                Optional.ofNullable(dob),
                Optional.empty(),
                id == null ? null : List.of(id),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static SanctionedEntity entity(
            String id,
            EntityType type,
            String name,
            LocalDate dob,
            List<Identifier> ids,
            List<String> nationalities) {
        NameInfo n =
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN);
        return new SanctionedEntity(
                id,
                type,
                ListSource.OFAC_SDN,
                n,
                null,
                null,
                ids,
                nationalities,
                null,
                dob == null ? List.of() : List.of(dob),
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
                null);
    }
}
