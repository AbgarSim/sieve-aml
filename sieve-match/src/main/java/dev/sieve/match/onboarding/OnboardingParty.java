package dev.sieve.match.onboarding;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A person or company to screen at onboarding: the customer itself or someone behind it.
 *
 * @param role {@code customer}, {@code owner}, {@code director}, {@code signatory} or {@code
 *     representative}
 * @param company {@code true} for a company, {@code false} for a person
 * @param name the name to screen
 * @param aliases other names and spellings
 * @param dateOfBirth date of birth as YYYY, YYYY-MM or YYYY-MM-DD, for people
 * @param country nationality or country of registration, ISO alpha-2 or a country name
 * @param identifiers passport, ID, registration or tax numbers
 * @param address an address
 * @param gender {@code M}, {@code F} or {@code O}, for people
 * @param ownership share owned in percent, for owners
 */
public record OnboardingParty(
        String role,
        boolean company,
        String name,
        List<String> aliases,
        Optional<String> dateOfBirth,
        Optional<String> country,
        List<String> identifiers,
        Optional<String> address,
        Optional<String> gender,
        Optional<Double> ownership) {

    /** Validates the party and copies its lists. */
    public OnboardingParty {
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(name, "name must not be null");
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
        identifiers = identifiers == null ? List.of() : List.copyOf(identifiers);
        dateOfBirth = blankToEmpty(dateOfBirth);
        country = blankToEmpty(country);
        address = blankToEmpty(address);
        gender = blankToEmpty(gender);
        ownership = ownership == null ? Optional.empty() : ownership;
    }

    private static Optional<String> blankToEmpty(Optional<String> value) {
        return value == null
                ? Optional.empty()
                : value.map(String::strip).filter(s -> !s.isEmpty());
    }
}
