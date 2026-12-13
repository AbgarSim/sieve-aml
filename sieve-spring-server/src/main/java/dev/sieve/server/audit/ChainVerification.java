package dev.sieve.server.audit;

/**
 * The result of checking the audit trail's hash chain.
 *
 * @param intact {@code true} when every record's hash matches its content and links to the record
 *     before, with no gaps
 * @param records number of records checked
 * @param headHash hash of the last record, which a compliance team can note down to prove later
 *     that nothing before it changed
 * @param firstBadSeq position of the first record that fails, or {@code null}
 * @param problem what failed, or {@code null}
 */
public record ChainVerification(
        boolean intact, long records, String headHash, Long firstBadSeq, String problem) {}
