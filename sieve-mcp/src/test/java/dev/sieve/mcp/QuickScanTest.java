package dev.sieve.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.EntityType;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The quick scan that answers while the full indexes are built, on the sample snapshot. */
class QuickScanTest {

    private static Snapshot snapshot;

    @BeforeAll
    static void load() throws Exception {
        snapshot =
                Snapshot.load(
                        new DirectoryDataSource(SieveToolsTest.SAMPLE), SieveMcpServer.mapper());
    }

    @Test
    void shouldFindListedPersonByNameInAnyWordOrder() {
        List<MatchResult> direct =
                snapshot.quickScreen(ScreeningRequest.of("Viktor Anatolyevich Dubrovin", 0.80));
        List<MatchResult> reversed =
                snapshot.quickScreen(ScreeningRequest.of("DUBROVIN, Viktor Anatolyevich", 0.80));

        assertThat(direct).isNotEmpty();
        assertThat(direct.get(0).score()).isEqualTo(1.0);
        assertThat(direct.get(0).matchAlgorithm()).isEqualTo(QuickScan.ALGORITHM);
        assertThat(reversed).isNotEmpty();
        assertThat(reversed.get(0).entity().id()).isEqualTo(direct.get(0).entity().id());
        assertThat(reversed.get(0).score()).isGreaterThanOrEqualTo(0.95);
    }

    @Test
    void shouldIgnoreAccentsAndCase() {
        assertThat(QuickScan.fold("  Viktór  DUBROVIN-Jr. ")).isEqualTo("viktor dubrovin jr");
    }

    @Test
    void shouldSkipCompaniesWhenAPersonIsAsked() {
        List<MatchResult> results =
                snapshot.quickScreen(
                        new ScreeningRequest(
                                "Viktor Anatolyevich Dubrovin",
                                Optional.of(EntityType.ORGANIZATION),
                                Optional.empty(),
                                0.95));

        assertThat(results).noneMatch(r -> r.entity().entityType() == EntityType.INDIVIDUAL);
    }

    @Test
    void shouldFindNothingForAnUnrelatedName() {
        assertThat(snapshot.quickScreen(ScreeningRequest.of("Zzyzx Qwertyuiop", 0.95))).isEmpty();
    }
}
