package dev.sieve.ingest.ukpsc;

import java.util.List;
import java.util.Objects;

/**
 * The owners the UK register names for a company that is itself on a sanctions list.
 *
 * @param companyNumber the UK company number the lists state
 * @param listedRecords the list records that state the number, as {@code SOURCE/id}
 * @param owners the current owners, in the register's order
 */
public record PscCompanyOwners(
        String companyNumber, List<String> listedRecords, List<PscOwner> owners) {

    /** Copies the lists. */
    public PscCompanyOwners {
        Objects.requireNonNull(companyNumber, "companyNumber");
        listedRecords = List.copyOf(listedRecords);
        owners = List.copyOf(owners);
    }
}
