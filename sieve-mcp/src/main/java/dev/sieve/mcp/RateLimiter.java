package dev.sieve.mcp;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-client token buckets for the hosted server: each client gets {@code burst} requests at once
 * and then {@code perMinute} a minute. Clients idle for longer than a full refill are forgotten.
 */
final class RateLimiter {

    private final double perMinute;
    private final double burst;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    /**
     * @param perMinute requests a client may make each minute once its burst is spent
     * @param burst requests a client may make at once
     * @param clock the clock buckets refill by
     */
    RateLimiter(int perMinute, int burst, Clock clock) {
        if (perMinute < 1 || burst < 1) {
            throw new IllegalArgumentException("perMinute and burst must be at least 1");
        }
        this.perMinute = perMinute;
        this.burst = burst;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Takes one request from a client's bucket.
     *
     * @param client the client's key, such as its IP address
     * @return zero when the request may go ahead, otherwise how long until it may
     */
    Duration acquire(String client) {
        long now = clock.millis();
        Bucket bucket = buckets.computeIfAbsent(client, k -> new Bucket(burst, now));
        synchronized (bucket) {
            bucket.refill(now, perMinute, burst);
            if (bucket.tokens >= 1) {
                bucket.tokens -= 1;
                return Duration.ZERO;
            }
            double minutes = (1 - bucket.tokens) / perMinute;
            return Duration.ofMillis(Math.max(1, (long) Math.ceil(minutes * 60_000)));
        }
    }

    /** Forgets clients whose bucket has refilled, so the map does not grow without bound. */
    void evictIdle() {
        long now = clock.millis();
        buckets.entrySet()
                .removeIf(
                        e -> {
                            synchronized (e.getValue()) {
                                e.getValue().refill(now, perMinute, burst);
                                return e.getValue().tokens >= burst;
                            }
                        });
    }

    /** Clients with a bucket. */
    int clients() {
        return buckets.size();
    }

    private static final class Bucket {
        private double tokens;
        private long updated;

        Bucket(double tokens, long updated) {
            this.tokens = tokens;
            this.updated = updated;
        }

        void refill(long now, double perMinute, double burst) {
            if (now > updated) {
                tokens = Math.min(burst, tokens + (now - updated) * perMinute / 60_000.0);
                updated = now;
            }
        }
    }
}
