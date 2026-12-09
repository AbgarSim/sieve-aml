package dev.sieve.cli.command;

import dev.sieve.cli.CliContext;
import dev.sieve.core.crypto.WalletLookup;
import dev.sieve.core.index.EntityIndex;
import dev.sieve.core.match.MatchEngine;
import dev.sieve.core.match.MatchResult;
import dev.sieve.core.match.ScreeningCriteria;
import dev.sieve.core.match.ScreeningRequest;
import dev.sieve.core.model.ListSource;
import dev.sieve.core.model.SanctionedEntity;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Help.Ansi;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * CLI command to screen a name, or with {@code --wallet} a crypto wallet address, against loaded
 * sanctions lists.
 *
 * <p>Exit codes: 0 = no match, 1 = match found, 2 = error. This makes the command suitable for
 * CI/CD pipeline integration.
 */
@Command(
        name = "screen",
        mixinStandardHelpOptions = true,
        description = "Screen a name, or a crypto wallet address, against sanctions lists")
public class ScreenCommand implements Callable<Integer> {

    private static final Ansi ANSI = Ansi.AUTO;

    @Parameters(index = "0", arity = "0..1", description = "Name to screen")
    private String name;

    @Option(
            names = "--wallet",
            description =
                    "Crypto wallet address to screen on its own: an exact match after per-chain"
                            + " normalisation, no name needed")
    private String wallet;

    @Option(
            names = {"--threshold", "-t"},
            description = "Minimum match score (0.0-1.0, default: 0.80)",
            defaultValue = "0.80")
    private double threshold;

    @Option(
            names = {"--list", "-l"},
            description = "Screen against a specific list (e.g., ofac-sdn)")
    private String list;

    @Option(
            names = "--dob",
            description = "Date of birth: YYYY, YYYY-MM or YYYY-MM-DD; weighed into the score")
    private String dateOfBirth;

    @Option(names = "--place-of-birth", description = "Place of birth")
    private String placeOfBirth;

    @Option(
            names = "--country",
            description = "Country of nationality, citizenship, residence or registration")
    private String country;

    @Option(names = "--address", description = "Address")
    private String address;

    @Option(
            names = "--id",
            description =
                    "Identifier value (passport, national id, tax id, LEI, registration number);"
                            + " repeatable")
    private List<String> identifiers;

    @Option(names = "--gender", description = "Gender: male, female or other")
    private String gender;

    @Option(
            names = {"--max-results", "-n"},
            description = "Maximum results to display (default: 20)",
            defaultValue = "20")
    private int maxResults;

    /** Screens the name and returns the exit code: 0 for no match, 1 for a match. */
    @Override
    public Integer call() {
        if (wallet != null) {
            return screenWallet();
        }
        if (name == null || name.isBlank()) {
            System.err.println("Error: give a name to screen, or --wallet <address>");
            return 2;
        }
        ScreeningCriteria criteria;
        try {
            criteria =
                    ScreeningCriteria.parse(
                            dateOfBirth, placeOfBirth, country, address, identifiers, gender);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            return 2;
        }

        CliContext ctx = CliContext.instance();
        EntityIndex index = ctx.entityIndex();

        if (index.size() == 0) {
            System.out.println("Index is empty — fetching lists first...");
            System.out.println();
            ctx.orchestrator().ingest(index);
            System.out.println();
        }

        Optional<Set<ListSource>> sources =
                list != null ? Optional.of(Set.of(ListSource.fromString(list))) : Optional.empty();

        ScreeningRequest request =
                new ScreeningRequest(name, Optional.empty(), sources, threshold, criteria);

        MatchEngine engine = ctx.matchEngine();
        List<MatchResult> results = engine.screen(request, index);

        if (results.isEmpty()) {
            System.out.println(
                    ANSI.string(
                            String.format(
                                    "@|green No matches found|@ for \"%s\" (threshold=%.2f)",
                                    name, threshold)));
            return ExitCode.OK;
        }

        System.out.println(
                ANSI.string(
                        String.format(
                                "@|bold,yellow %d match(es) found|@ for \"%s\" (threshold=%.2f)%n",
                                results.size(), name, threshold)));

        printResultsTable(results.stream().limit(maxResults).toList());
        if (!criteria.isEmpty()) {
            printEvidence(results.stream().limit(maxResults).toList());
        }
        return 1;
    }

    private int screenWallet() {
        CliContext ctx = CliContext.instance();
        EntityIndex index = ctx.entityIndex();
        if (index.size() == 0) {
            System.out.println("Index is empty — fetching lists first...");
            System.out.println();
            ctx.orchestrator().ingest(index);
            System.out.println();
        }
        Optional<Set<ListSource>> sources =
                list != null ? Optional.of(Set.of(ListSource.fromString(list))) : Optional.empty();
        WalletLookup.Result result;
        try {
            result = WalletLookup.screen(wallet, index.all(), sources, index::findById);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            return 2;
        }
        if (!result.hit()) {
            System.out.println(
                    ANSI.string(
                            String.format(
                                    "@|green Not on any list|@: %s (format: %s)",
                                    result.normalizedAddress(), result.chain())));
            return ExitCode.OK;
        }
        System.out.println(
                ANSI.string(
                        String.format(
                                "@|bold,red Listed|@: %s (format: %s), %d record(s)%n",
                                result.normalizedAddress(),
                                result.chain(),
                                result.matches().size())));
        printEntities(result.matches());
        if (!result.holders().isEmpty()) {
            System.out.println();
            System.out.println("  Linked by the list to:");
            printEntities(result.holders());
        }
        return 1;
    }

    private static void printEntities(List<SanctionedEntity> entities) {
        for (SanctionedEntity e : entities) {
            System.out.printf(
                    "  %-40s  %-17s  %-13s  %s%n",
                    truncate(e.primaryName().fullName(), 40),
                    e.listSource().name(),
                    e.entityType().name(),
                    e.id());
        }
    }

    private void printResultsTable(List<MatchResult> results) {
        String header =
                String.format(
                        "  %-6s  %-40s  %-15s  %-12s  %-15s",
                        "Score", "Name", "Source", "Type", "Algorithm");
        System.out.println(header);
        System.out.println("  " + "-".repeat(header.length() - 2));

        for (MatchResult result : results) {
            System.out.println(
                    ANSI.string(
                            String.format(
                                    "  @|bold %.4f|@  %-40s  %-15s  %-12s  %-15s",
                                    result.score(),
                                    truncate(result.entity().primaryName().fullName(), 40),
                                    result.entity().listSource().name(),
                                    result.entity().entityType().name(),
                                    result.matchAlgorithm())));
        }
    }

    private static void printEvidence(List<MatchResult> results) {
        System.out.println();
        System.out.println("  Facts beyond the name (name score -> score):");
        for (MatchResult result : results) {
            String facts =
                    result.evidence().stream()
                            .map(
                                    f ->
                                            f.field()
                                                    + " "
                                                    + f.outcome().name().toLowerCase(Locale.ROOT)
                                                    + (f.recordValue().isEmpty()
                                                            ? ""
                                                            : " (" + f.recordValue() + ")"))
                            .collect(Collectors.joining(", "));
            System.out.printf(
                    "  %.4f -> %.4f  %-40s  %s%n",
                    result.nameScore(),
                    result.score(),
                    truncate(result.entity().primaryName().fullName(), 40),
                    facts);
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 3) + "...";
    }
}
