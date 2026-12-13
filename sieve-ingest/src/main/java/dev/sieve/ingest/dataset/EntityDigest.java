package dev.sieve.ingest.dataset;

import dev.sieve.core.model.SanctionedEntity;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * A 64-bit digest of what a list says about a record, so that a record whose content changed can be
 * told from one that was only fetched again. The fetch time ({@code lastUpdated}) and provenance
 * (first and last seen) change on every fetch and are left out.
 */
public final class EntityDigest {

    private EntityDigest() {}

    /**
     * The digest of a record's content.
     *
     * @param e the record
     * @return the first 8 bytes of a SHA-256 over the record's listed content
     */
    public static long of(SanctionedEntity e) {
        String content =
                String.join(
                        "\u001f",
                        e.id(),
                        String.valueOf(e.entityType()),
                        String.valueOf(e.listSource()),
                        String.valueOf(e.primaryName()),
                        String.valueOf(e.aliases()),
                        String.valueOf(e.addresses()),
                        String.valueOf(e.identifiers()),
                        String.valueOf(e.nationalities()),
                        String.valueOf(e.citizenships()),
                        String.valueOf(e.datesOfBirth()),
                        String.valueOf(e.placesOfBirth()),
                        String.valueOf(e.gender()),
                        String.valueOf(e.deceased()),
                        String.valueOf(e.remarks()),
                        String.valueOf(e.listingReasons()),
                        String.valueOf(e.vessel()),
                        String.valueOf(e.programs()),
                        String.valueOf(e.listedDate()),
                        String.valueOf(e.topics()),
                        String.valueOf(e.relations()));
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(content.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(hash).getLong();
        } catch (NoSuchAlgorithmException e1) {
            throw new IllegalStateException("SHA-256 is not available", e1);
        }
    }
}
