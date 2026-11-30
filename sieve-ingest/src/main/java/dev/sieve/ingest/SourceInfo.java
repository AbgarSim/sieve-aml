package dev.sieve.ingest;

import dev.sieve.core.model.ListSource;
import java.net.URI;
import java.util.Objects;

/**
 * Static facts about a sanctions list: who publishes it, for which jurisdiction, and in what
 * format.
 *
 * @param source the list
 * @param authority the body that publishes the list
 * @param jurisdiction ISO 3166-1 alpha-2 code of the issuing country, or {@code EU} or {@code UN}
 * @param format the download format the provider parses
 * @param homepage the publisher's page for the list
 * @param description a few sentences on what the list is and who is on it
 * @param reuse what the publisher's terms allow for republishing the list, and the credit it asks
 *     for
 */
public record SourceInfo(
        ListSource source,
        String authority,
        String jurisdiction,
        Format format,
        URI homepage,
        String description,
        Reuse reuse) {

    /** Download formats of the published lists. */
    public enum Format {
        XML,
        JSON,
        XLSX,
        CSV,
        HTML,
        PDF,
        ODS
    }

    /** How far the publisher's terms allow the list to be republished in bulk. */
    public enum ReuseStatus {
        /** An open licence, a public domain dedication or a public domain work: republished. */
        OPEN,
        /** No terms found, or terms that do not clearly allow it: not republished. */
        UNCLEAR,
        /** The terms say redistribution needs the publisher's permission: not republished. */
        RESTRICTED
    }

    /**
     * The reuse terms of a list, as its publisher states them.
     *
     * @param status whether the list may be republished in bulk
     * @param licence the licence or legal basis, e.g. {@code CC BY 4.0}; empty when none is stated
     * @param terms the page that states the terms, or {@code null} when none was found
     * @param attribution the credit to give when republishing; empty when none is asked for
     */
    public record Reuse(ReuseStatus status, String licence, URI terms, String attribution) {

        public Reuse {
            Objects.requireNonNull(status, "status must not be null");
            licence = licence == null ? "" : licence;
            attribution = attribution == null ? "" : attribution;
        }

        /** Whether the list's records may go into the bulk download files. */
        public boolean republishable() {
            return status == ReuseStatus.OPEN;
        }
    }

    public SourceInfo {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(authority, "authority must not be null");
        Objects.requireNonNull(jurisdiction, "jurisdiction must not be null");
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(homepage, "homepage must not be null");
        Objects.requireNonNull(description, "description must not be null");
        Objects.requireNonNull(reuse, "reuse must not be null");
    }
}
