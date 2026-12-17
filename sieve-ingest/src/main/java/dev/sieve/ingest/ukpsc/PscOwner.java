package dev.sieve.ingest.ukpsc;

import java.time.LocalDate;
import java.util.Objects;

/**
 * An owner of a listed UK company, as the register of people with significant control names it.
 *
 * <p>Only what shows who stands behind the company is kept: the name, whether the owner is a person
 * or a company, the country it lives in or is registered in, and how it controls the company. The
 * register's month and year of birth, nationality and address are not kept.
 *
 * @param id the register's own id for the entry, prefixed {@code psc-}, by which a removal request
 *     names it
 * @param kind {@code person}, {@code company}, {@code legal-person} (a government or other body) or
 *     {@code protected} (Companies House withholds the details)
 * @param name the name, given names first and without a title; {@code null} when protected
 * @param country the country of residence or registration, or {@code null}
 * @param control how the owner controls the company, in plain words
 * @param share the lower bound of the share band, or {@code null}
 * @param notifiedOn when the company told the register, or {@code null}
 * @param listedRecord the owner's own record when it is on a list, as {@code SOURCE/id}, or {@code
 *     null}
 */
public record PscOwner(
        String id,
        String kind,
        String name,
        String country,
        String control,
        Double share,
        LocalDate notifiedOn,
        String listedRecord) {

    /** Validates the required fields. */
    public PscOwner {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(control, "control");
    }
}
