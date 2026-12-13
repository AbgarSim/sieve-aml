package dev.sieve.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One item the service pushes: a regulator notice, an enforcement release or a news article of a
 * suspected breach.
 *
 * @param id stable key, the same each time the item is read
 * @param type what it is
 * @param source who published it: OFAC, OFSI, FINCEN, DOJ, BIS or the news site's domain
 * @param title the title as published
 * @param url the item
 * @param published the publication date the publisher gives, if any
 * @param seenAt when the service first saw it, or for news when the news index saw it
 * @param seeded whether it was already there when the service started following its source, so
 *     {@code seenAt} is the start time rather than when it appeared
 * @param programs sanctions programs the title names
 * @param targets countries those programs target, as ISO codes
 * @param image the picture a news article shares as its preview, an https address, if any
 */
public record LiveEvent(
        String id,
        Type type,
        String source,
        String title,
        String url,
        Optional<LocalDate> published,
        Instant seenAt,
        boolean seeded,
        List<String> programs,
        List<String> targets,
        Optional<String> image) {

    /** What an item is. */
    public enum Type {
        /** A notice a regulator published: designations, removals, licences, advisories. */
        NOTICE,
        /** A published enforcement step: a criminal case or a penalty. */
        ENFORCEMENT,
        /** A news article of a suspected breach. Unverified: what the article says. */
        NEWS
    }

    /** Validates and copies. */
    public LiveEvent {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(url, "url must not be null");
        Objects.requireNonNull(published, "published must not be null");
        Objects.requireNonNull(seenAt, "seenAt must not be null");
        programs = List.copyOf(programs);
        targets = List.copyOf(targets);
        Objects.requireNonNull(image, "image must not be null");
    }

    /** An item without a picture. */
    public LiveEvent(
            String id,
            Type type,
            String source,
            String title,
            String url,
            Optional<LocalDate> published,
            Instant seenAt,
            boolean seeded,
            List<String> programs,
            List<String> targets) {
        this(
                id,
                type,
                source,
                title,
                url,
                published,
                seenAt,
                seeded,
                programs,
                targets,
                Optional.empty());
    }

    /** Whether an authority published it. News is not verified. */
    public boolean verified() {
        return type != Type.NEWS;
    }
}
