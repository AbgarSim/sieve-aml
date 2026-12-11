package dev.sieve.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EventStoreTest {

    static final Instant NOW = Instant.parse("2026-12-11T21:00:00Z");

    static LiveEvent event(String id, Instant seenAt) {
        return new LiveEvent(
                id,
                LiveEvent.Type.NOTICE,
                "OFAC",
                "Title " + id,
                "https://example.org/" + id,
                Optional.empty(),
                seenAt,
                false,
                List.of(),
                List.of());
    }

    @Test
    void shouldTellListenersOnlyOfNewItemsWhenTheSameItemIsReadAgain() {
        EventStore store = new EventStore(Duration.ofHours(48), Clock.fixed(NOW, ZoneOffset.UTC));
        List<String> told = new ArrayList<>();
        store.listen(e -> told.add(e.id()));

        store.offer(List.of(event("a", NOW)));
        store.offer(List.of(event("a", NOW.plusSeconds(60)), event("b", NOW)));

        assertThat(told).containsExactly("a", "b");
        assertThat(store.recent()).extracting(LiveEvent::seenAt).contains(NOW);
    }

    @Test
    void shouldDropItemsOlderThanTheWindowWhenOffered() {
        EventStore store = new EventStore(Duration.ofHours(48), Clock.fixed(NOW, ZoneOffset.UTC));

        List<LiveEvent> added =
                store.offer(
                        List.of(event("old", NOW.minus(Duration.ofHours(49))), event("new", NOW)));

        assertThat(added).extracting(LiveEvent::id).containsExactly("new");
    }

    @Test
    void shouldListNewestFirstWhenAsked() {
        EventStore store = new EventStore(Duration.ofHours(48), Clock.fixed(NOW, ZoneOffset.UTC));
        store.offer(List.of(event("older", NOW.minusSeconds(600)), event("newer", NOW)));

        assertThat(store.recent()).extracting(LiveEvent::id).containsExactly("newer", "older");
    }

    @Test
    void shouldMarkNewsUnverifiedWhenTyped() {
        LiveEvent news =
                new LiveEvent(
                        "n",
                        LiveEvent.Type.NEWS,
                        "example.org",
                        "t",
                        "u",
                        Optional.empty(),
                        NOW,
                        false,
                        List.of(),
                        List.of());

        assertThat(news.verified()).isFalse();
        assertThat(event("x", NOW).verified()).isTrue();
    }
}
