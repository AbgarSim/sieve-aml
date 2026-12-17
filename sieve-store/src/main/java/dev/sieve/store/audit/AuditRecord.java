package dev.sieve.store.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * A stored screening: the entry, its position in the trail and the hash that chains it to the
 * record before it.
 *
 * <p>The hash is SHA-256 over the previous record's hash followed by every field of this record,
 * each written as its UTF-8 byte length, a colon and the value ({@code -1:} for a missing value).
 * The first record's previous hash is 64 zeros. Anyone holding an export can recompute the chain
 * with {@link #hashOf(long, AuditEntry, String)}.
 *
 * @param seq position in the trail, starting at 1 with no gaps
 * @param entry the screening
 * @param prevHash hash of the record before, or 64 zeros for the first
 * @param hash hash of this record
 */
public record AuditRecord(long seq, AuditEntry entry, String prevHash, String hash) {

    /** The previous hash of the first record. */
    public static final String GENESIS_HASH = "0".repeat(64);

    public AuditRecord {
        Objects.requireNonNull(entry, "entry must not be null");
        Objects.requireNonNull(prevHash, "prevHash must not be null");
        Objects.requireNonNull(hash, "hash must not be null");
    }

    /**
     * Places an entry after the given record in the chain.
     *
     * @param seq the new record's position
     * @param entry the screening
     * @param prevHash the hash of the record before
     * @return the sealed record
     */
    public static AuditRecord seal(long seq, AuditEntry entry, String prevHash) {
        return new AuditRecord(seq, entry, prevHash, hashOf(seq, entry, prevHash));
    }

    /**
     * Returns whether the stored hash matches the record's content.
     *
     * @return {@code true} when nothing in the record changed since it was written
     */
    public boolean hashMatches() {
        return hash.equals(hashOf(seq, entry, prevHash));
    }

    /**
     * Computes a record's hash.
     *
     * @param seq the record's position
     * @param e the screening
     * @param prevHash the hash of the record before
     * @return the lower-case hex SHA-256
     */
    public static String hashOf(long seq, AuditEntry e, String prevHash) {
        StringBuilder sb = new StringBuilder(e.request().length() + e.result().length() + 512);
        for (Object field :
                new Object[] {
                    prevHash,
                    seq,
                    e.id(),
                    e.recordedAt(),
                    e.kind(),
                    e.batchId(),
                    e.actor(),
                    e.reference(),
                    e.query(),
                    e.outcome(),
                    e.matchCount(),
                    e.topScore(),
                    e.threshold(),
                    e.algorithmVersion(),
                    e.datasetVersion(),
                    e.durationMs(),
                    e.request(),
                    e.result(),
                    e.dataset()
                }) {
            if (field == null) {
                sb.append("-1:");
            } else {
                String value = field.toString();
                sb.append(value.getBytes(StandardCharsets.UTF_8).length).append(':').append(value);
            }
        }
        return sha256(sb.toString());
    }

    /**
     * SHA-256 of a text as lower-case hex.
     *
     * @param text the text, read as UTF-8
     * @return 64 hex characters
     */
    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
