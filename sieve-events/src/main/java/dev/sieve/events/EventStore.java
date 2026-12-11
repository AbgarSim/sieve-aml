package dev.sieve.events;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The items of the last {@link #window}, one per id, and the listeners told of each new one.
 * Thread-safe.
 */
final class EventStore {

    /** Items kept at most; the oldest go first. */
    static final int MAX = 2000;

    private final Map<String, LiveEvent> byId = new LinkedHashMap<>();
    private final List<Consumer<LiveEvent>> listeners = new CopyOnWriteArrayList<>();
    private final Duration window;
    private final Clock clock;

    EventStore(Duration window, Clock clock) {
        this.window = Objects.requireNonNull(window, "window must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Adds what a source read; items already held are left as they are, so their first-seen time
     * stays.
     *
     * @param events what was read
     * @return the items that were new, which listeners were told of
     */
    List<LiveEvent> offer(List<LiveEvent> events) {
        Instant cutoff = clock.instant().minus(window);
        List<LiveEvent> added = new ArrayList<>();
        synchronized (byId) {
            for (LiveEvent e : events) {
                if (e.seenAt().isBefore(cutoff) || byId.containsKey(e.id())) {
                    continue;
                }
                byId.put(e.id(), e);
                added.add(e);
            }
            prune(cutoff);
        }
        added.sort(Comparator.comparing(LiveEvent::seenAt));
        for (LiveEvent e : added) {
            listeners.forEach(l -> l.accept(e));
        }
        return added;
    }

    /** Whether an id is held. */
    boolean contains(String id) {
        synchronized (byId) {
            return byId.containsKey(id);
        }
    }

    /** The items held, newest first. */
    List<LiveEvent> recent() {
        Instant cutoff = clock.instant().minus(window);
        List<LiveEvent> out;
        synchronized (byId) {
            prune(cutoff);
            out = new ArrayList<>(byId.values());
        }
        out.sort(Comparator.comparing(LiveEvent::seenAt).reversed());
        return out;
    }

    /** Tells a listener of each new item until it is removed. */
    void listen(Consumer<LiveEvent> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener must not be null"));
    }

    void unlisten(Consumer<LiveEvent> listener) {
        listeners.remove(listener);
    }

    int listenerCount() {
        return listeners.size();
    }

    private void prune(Instant cutoff) {
        byId.values().removeIf(e -> e.seenAt().isBefore(cutoff));
        if (byId.size() > MAX) {
            List<LiveEvent> all = new ArrayList<>(byId.values());
            all.sort(Comparator.comparing(LiveEvent::seenAt));
            for (int i = 0; i < all.size() - MAX; i++) {
                byId.remove(all.get(i).id());
            }
        }
    }
}
