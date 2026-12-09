package dev.sieve.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Reads a snapshot from a local directory, such as the output of {@code sieve snapshot}. */
final class DirectoryDataSource implements DataSource {

    private final Path root;

    DirectoryDataSource(Path root) {
        this.root =
                Objects.requireNonNull(root, "root must not be null").toAbsolutePath().normalize();
    }

    @Override
    public byte[] read(String path) throws IOException {
        Path file = root.resolve(path).normalize();
        if (!file.startsWith(root)) {
            throw new IOException("Path outside the data directory: " + path);
        }
        return Files.readAllBytes(file);
    }

    @Override
    public String location() {
        return root.toString();
    }

    @Override
    public String siteUrl() {
        return "";
    }
}
