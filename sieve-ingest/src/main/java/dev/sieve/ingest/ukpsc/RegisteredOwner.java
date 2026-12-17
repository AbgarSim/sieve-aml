package dev.sieve.ingest.ukpsc;

/**
 * A current owner of a UK company as the Companies House API gives it, for screening the owner
 * during onboarding. This is the full entry a server needs to screen well (month and year of birth,
 * nationality); it is the deployment's own processing and never published by Sieve.
 *
 * @param kind {@code person}, {@code company}, {@code legal-person} or {@code protected}
 * @param name the name, given names first and without a title; {@code null} when protected
 * @param birthMonth month and year of birth as {@code YYYY-MM}, or {@code null}
 * @param nationality the nationality, or {@code null}
 * @param country the country of residence (people) or registration (companies), or {@code null}
 * @param registrationNumber a company owner's registration number, or {@code null}
 * @param control how the owner controls the company, in plain words
 * @param share the lower bound of the largest share band, or {@code null}
 */
public record RegisteredOwner(
        String kind,
        String name,
        String birthMonth,
        String nationality,
        String country,
        String registrationNumber,
        String control,
        Double share) {}
