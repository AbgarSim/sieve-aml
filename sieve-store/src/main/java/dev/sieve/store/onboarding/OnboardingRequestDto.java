package dev.sieve.store.onboarding;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * An onboarding scan: the customer, the people and companies behind it and its wallets.
 *
 * @param customer the customer
 * @param relatedParties owners, directors, signatories and representatives
 * @param wallets crypto wallet addresses
 * @param threshold minimum match score, the server default when absent
 * @param ukCompanyNumber the customer's UK company number: when the server has a Companies House
 *     API key, the owners the UK register names for it are added to the related parties and
 *     screened too
 */
public record OnboardingRequestDto(
        @NotNull @Valid PartyDto customer,
        @Valid @Size(max = 50) List<PartyDto> relatedParties,
        @Size(max = 50) List<String> wallets,
        @DecimalMin("0.0") @DecimalMax("1.0") Double threshold,
        @Schema(example = "06527449") @Size(max = 12) String ukCompanyNumber) {

    /**
     * A person or company to screen.
     *
     * @param role customer, owner, director, signatory or representative
     * @param type person or company
     * @param name the name
     * @param aliases other names
     * @param dateOfBirth YYYY, YYYY-MM or YYYY-MM-DD
     * @param country nationality or country of registration
     * @param identifiers passport, ID, registration or tax numbers
     * @param address an address
     * @param gender M, F or O
     * @param ownership share owned in percent, for owners
     */
    public record PartyDto(
            @Schema(example = "customer") String role,
            @Schema(
                            example = "person",
                            allowableValues = {"person", "company"})
                    String type,
            @NotBlank @Schema(example = "Ivan Petrov") String name,
            List<String> aliases,
            @Schema(example = "1970-05-12") String dateOfBirth,
            @Schema(example = "RU") String country,
            List<String> identifiers,
            String address,
            String gender,
            Double ownership) {}
}
