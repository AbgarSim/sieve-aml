package dev.sieve.server.monitoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Compares a customer's stored hits with the hits of a new screening. */
final class HitChanges {

    private HitChanges() {}

    /**
     * A record found by a screening.
     *
     * @param list the record's list
     * @param entityId the record's id
     * @param name the record's primary name
     * @param score the match score
     * @param recordDigest digest of the record's content
     */
    record Found(String list, String entityId, String name, double score, String recordDigest) {

        String key() {
            return list + "/" + entityId;
        }
    }

    /**
     * One difference.
     *
     * @param change {@code NEW}, {@code CHANGED} or {@code REMOVED}
     * @param list the record's list
     * @param entityId the record's id
     * @param name the record's primary name
     * @param score the score now, {@code null} when removed
     * @param previousScore the score before, {@code null} when new
     */
    record Change(
            String change,
            String list,
            String entityId,
            String name,
            Double score,
            Double previousScore) {}

    /**
     * Finds new hits, hits whose record the list changed, and hits that are gone. A score that
     * moved while the record stayed the same is not a change.
     *
     * @param stored the hits stored for the customer
     * @param found the hits of the new screening
     * @return the differences, new and changed first in result order, then removed
     */
    static List<Change> between(List<MonitoringHit> stored, List<Found> found) {
        Map<String, MonitoringHit> before = new LinkedHashMap<>();
        for (MonitoringHit h : stored) {
            before.put(h.key(), h);
        }
        List<Change> changes = new ArrayList<>();
        for (Found f : found) {
            MonitoringHit was = before.remove(f.key());
            if (was == null) {
                changes.add(new Change("NEW", f.list(), f.entityId(), f.name(), f.score(), null));
            } else if (!was.recordDigest().equals(f.recordDigest())) {
                changes.add(
                        new Change(
                                "CHANGED",
                                f.list(),
                                f.entityId(),
                                f.name(),
                                f.score(),
                                was.score()));
            }
        }
        for (MonitoringHit gone : before.values()) {
            changes.add(
                    new Change(
                            "REMOVED",
                            gone.list(),
                            gone.entityId(),
                            gone.name(),
                            null,
                            gone.score()));
        }
        return changes;
    }
}
