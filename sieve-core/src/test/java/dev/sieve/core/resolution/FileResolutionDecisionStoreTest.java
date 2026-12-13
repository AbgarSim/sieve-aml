package dev.sieve.core.resolution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileResolutionDecisionStoreTest {

    @TempDir Path dir;

    @Test
    void shouldKeepDecisionsWhenReopened() {
        Path file = dir.resolve("sub/decisions.tsv");
        FileResolutionDecisionStore store = new FileResolutionDecisionStore(file);
        ResolutionDecision decision =
                new ResolutionDecision(
                        "d1",
                        ResolutionDecision.Kind.SPLIT,
                        "ofac-sdn-1",
                        "eu-2",
                        Instant.parse("2026-12-13T10:00:00Z"),
                        "analyst\t7",
                        "Different people:\nsee passport\\scan");
        store.add(decision);
        store.add(
                new ResolutionDecision(
                        "d2",
                        ResolutionDecision.Kind.MERGE,
                        "uk-3",
                        "un-4",
                        Instant.parse("2026-12-13T11:00:00Z"),
                        null,
                        null));

        FileResolutionDecisionStore reopened = new FileResolutionDecisionStore(file);
        assertThat(reopened.all()).hasSize(2);
        assertThat(reopened.all().getFirst()).isEqualTo(decision);

        assertThat(reopened.remove("d2")).isPresent();
        assertThat(new FileResolutionDecisionStore(file).all()).containsExactly(decision);
    }

    @Test
    void shouldRejectDuplicateIdWhenAdded() {
        ResolutionDecisionStore store = ResolutionDecisionStore.inMemory();
        ResolutionDecision d =
                new ResolutionDecision(
                        "d1", ResolutionDecision.Kind.MERGE, "a", "b", Instant.now(), "", "");
        store.add(d);
        assertThatThrownBy(() -> store.add(d)).isInstanceOf(IllegalArgumentException.class);
        assertThat(store.remove("nope")).isEmpty();
    }

    @Test
    void shouldRejectDecisionWhenBothIdsAreTheSame() {
        assertThatThrownBy(
                        () ->
                                new ResolutionDecision(
                                        "d",
                                        ResolutionDecision.Kind.MERGE,
                                        "a",
                                        "a",
                                        Instant.now(),
                                        null,
                                        null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
