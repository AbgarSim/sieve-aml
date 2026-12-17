package dev.sieve.store.onboarding;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.index.InMemoryEntityIndex;
import dev.sieve.core.model.EntityType;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.NameInfo;
import dev.sieve.core.model.NameStrength;
import dev.sieve.core.model.NameType;
import dev.sieve.core.model.SanctionedEntity;
import dev.sieve.core.model.ScriptType;
import dev.sieve.ingest.ukpsc.RegisteredOwner;
import dev.sieve.match.CompositeMatchEngine;
import dev.sieve.match.ExactMatchEngine;
import dev.sieve.match.FuzzyMatchEngine;
import dev.sieve.match.NgramIndex;
import dev.sieve.match.NormalizedNameCache;
import dev.sieve.match.PhoneticMatchEngine;
import dev.sieve.match.TokenMatchEngine;
import dev.sieve.store.onboarding.OnboardingRequestDto.PartyDto;
import dev.sieve.store.onboarding.OnboardingResponseDto.PartyResultDto;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Registered owners of a UK company are added to an onboarding scan. Made-up parties only. */
class OnboardingOwnersTest {

    private static final RegisteredOwner LISTED_OWNER =
            new RegisteredOwner(
                    "person",
                    "Boris Ostrander KALVO",
                    "1961-04",
                    null,
                    "RU",
                    null,
                    "owns more than 75% of shares",
                    75.0);
    private static final RegisteredOwner DECLARED_OWNER =
            new RegisteredOwner(
                    "company",
                    "Harbour Test Holdings Ltd",
                    null,
                    null,
                    "CY",
                    "HE123",
                    "owns shares",
                    25.0);
    private static final RegisteredOwner WITHHELD =
            new RegisteredOwner("protected", null, null, null, null, null, "withheld", null);

    private final List<String> asked = new ArrayList<>();

    private OnboardingApi api(OnboardingApi.OwnerSource owners) {
        EntityIndex index = new InMemoryEntityIndex();
        index.add(entity("TEST-001", "KALVO, Boris Ostrander"));
        NormalizedNameCache cache = new NormalizedNameCache();
        NgramIndex ngrams = new NgramIndex();
        return new OnboardingApi(
                new CompositeMatchEngine(
                        List.of(
                                new ExactMatchEngine(cache, ngrams),
                                new FuzzyMatchEngine(cache, ngrams),
                                new PhoneticMatchEngine(cache, ngrams),
                                new TokenMatchEngine(cache, ngrams))),
                index,
                0.8,
                10,
                new OnboardingCaseStore(null, new ObjectMapper()),
                null,
                owners);
    }

    private static OnboardingRequestDto request(String number, List<PartyDto> parties) {
        return new OnboardingRequestDto(
                new PartyDto(
                        "customer",
                        "company",
                        "Quiet Test Trading Ltd",
                        null,
                        null,
                        "GB",
                        null,
                        null,
                        null,
                        null),
                parties,
                null,
                null,
                number);
    }

    @Test
    void shouldScreenUndeclaredOwnersFromTheRegister() {
        OnboardingApi api =
                api(
                        number -> {
                            asked.add(number);
                            return List.of(LISTED_OWNER, DECLARED_OWNER, WITHHELD);
                        });
        PartyDto declared =
                new PartyDto(
                        "owner",
                        "company",
                        "Harbour Test Holdings Ltd",
                        null,
                        null,
                        "CY",
                        null,
                        null,
                        null,
                        25.0);

        OnboardingResponseDto response =
                api.screen(request("sc 12345", List.of(declared)), "test", null);

        assertThat(asked).containsExactly("SC012345");
        assertThat(response.parties()).hasSize(3);
        PartyResultDto added = response.parties().get(2);
        assertThat(((PartyDto) added.party()).name()).isEqualTo("Boris Ostrander KALVO");
        assertThat(((PartyDto) added.party()).role()).isEqualTo("owner");
        assertThat(((PartyDto) added.party()).dateOfBirth()).isEqualTo("1961-04");
        assertThat(added.hits()).isNotEmpty();
        assertThat(added.notes())
                .contains("Found in the UK company register, not declared by the customer");
        assertThat(response.verdict()).isNotEqualTo("clear");
        assertThat(response.reasons())
                .anyMatch(
                        r ->
                                r.contains("3 current owners for company SC012345")
                                        && r.contains("1 not declared and added")
                                        && r.contains("1 withheld"));
    }

    @Test
    void shouldScreenAsDeclaredWhenTheLookupFails() {
        OnboardingApi api =
                api(
                        number -> {
                            throw new IOException("Companies House answered 500");
                        });

        OnboardingResponseDto response = api.screen(request("06527449", null), "test", null);

        assertThat(response.parties()).hasSize(1);
        assertThat(response.reasons())
                .contains("Owners not looked up in the UK register: Companies House answered 500");
    }

    @Test
    void shouldSayWhenNoKeyIsSetOrTheNumberIsWrong() {
        assertThat(api(null).screen(request("06527449", null), "test", null).reasons())
                .contains("Owners not looked up: this server has no Companies House API key");
        assertThat(
                        api(number -> List.of(LISTED_OWNER))
                                .screen(request("not-a-number!", null), "test", null)
                                .reasons())
                .anyMatch(r -> r.contains("is not a UK company number"));
        assertThat(api(null).screen(request(null, null), "test", null).reasons())
                .noneMatch(r -> r.contains("Owners"));
    }

    private static SanctionedEntity entity(String id, String name) {
        return new SanctionedEntity(
                id,
                EntityType.INDIVIDUAL,
                ListSource.OFAC_SDN,
                new NameInfo(
                        name,
                        null,
                        null,
                        null,
                        null,
                        NameType.PRIMARY,
                        NameStrength.STRONG,
                        ScriptType.LATIN),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.EPOCH);
    }
}
