package dev.sieve.core.resolution;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps decisions in a tab-separated file, one per line: id, kind, entity id, other entity id,
 * decided at, decided by, note. Tabs, newlines and backslashes inside values are escaped. The file
 * is rewritten whole on every change, through a temporary file, so a crash never leaves half a
 * line.
 */
public final class FileResolutionDecisionStore implements ResolutionDecisionStore {

    private static final Logger log = LoggerFactory.getLogger(FileResolutionDecisionStore.class);
    private static final String HEADER =
            "# id\tkind\tentityId\totherEntityId\tdecidedAt\tdecidedBy\tnote";

    private final Path file;
    private final List<ResolutionDecision> decisions = new ArrayList<>();

    /**
     * Opens the store, reading the file when it exists.
     *
     * @param file the decisions file, or {@code null} to keep decisions in memory only
     * @throws UncheckedIOException if the file exists but cannot be read
     * @throws IllegalArgumentException if a line is malformed
     */
    public FileResolutionDecisionStore(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (!line.isBlank() && !line.startsWith("#")) {
                        decisions.add(parse(line));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read resolution decisions " + file, e);
            }
            log.info("Resolution decisions loaded [file={}, decisions={}]", file, decisions.size());
        }
    }

    @Override
    public synchronized List<ResolutionDecision> all() {
        return List.copyOf(decisions);
    }

    @Override
    public synchronized void add(ResolutionDecision decision) {
        if (decisions.stream().anyMatch(d -> d.id().equals(decision.id()))) {
            throw new IllegalArgumentException("Decision " + decision.id() + " already exists");
        }
        decisions.add(decision);
        write();
    }

    @Override
    public synchronized Optional<ResolutionDecision> remove(String id) {
        for (int i = 0; i < decisions.size(); i++) {
            if (decisions.get(i).id().equals(id)) {
                ResolutionDecision removed = decisions.remove(i);
                write();
                return Optional.of(removed);
            }
        }
        return Optional.empty();
    }

    private void write() {
        if (file == null) {
            return;
        }
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (ResolutionDecision d : decisions) {
            sb.append(escape(d.id()))
                    .append('\t')
                    .append(d.kind().name())
                    .append('\t')
                    .append(escape(d.entityId()))
                    .append('\t')
                    .append(escape(d.otherEntityId()))
                    .append('\t')
                    .append(d.decidedAt())
                    .append('\t')
                    .append(escape(d.decidedBy()))
                    .append('\t')
                    .append(escape(d.note()))
                    .append('\n');
        }
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, sb, StandardCharsets.UTF_8);
            Files.move(
                    tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write resolution decisions " + file, e);
        }
    }

    private static ResolutionDecision parse(String line) {
        String[] cols = line.split("\t", -1);
        if (cols.length != 7) {
            throw new IllegalArgumentException("Expected 7 columns in decision line: " + line);
        }
        return new ResolutionDecision(
                unescape(cols[0]),
                ResolutionDecision.Kind.valueOf(cols[1]),
                unescape(cols[2]),
                unescape(cols[3]),
                Instant.parse(cols[4]),
                unescape(cols[5]),
                unescape(cols[6]));
    }

    static String escape(String value) {
        return value.replace("\\", "\\\\")
                .replace("\t", "\\t")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    static String unescape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                char n = value.charAt(++i);
                sb.append(
                        switch (n) {
                            case 't' -> '\t';
                            case 'n' -> '\n';
                            case 'r' -> '\r';
                            default -> n;
                        });
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
