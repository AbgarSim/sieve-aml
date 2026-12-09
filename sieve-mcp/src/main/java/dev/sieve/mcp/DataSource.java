package dev.sieve.mcp;

import java.io.IOException;

/**
 * Where the server reads the published Sieve data from: the files the {@code sieve snapshot}
 * command writes, such as {@code search-index.json} and {@code entities/SOURCE/N.json}.
 */
interface DataSource {

    /**
     * Reads one file of the snapshot.
     *
     * @param path the file's path relative to the snapshot root, such as {@code sources.json}
     * @return the file's bytes
     * @throws IOException if the file cannot be read
     */
    byte[] read(String path) throws IOException;

    /**
     * A short description of where the data comes from, shown to the user in results.
     *
     * @return the location, such as a URL or a directory
     */
    String location();

    /**
     * The base of links to the dashboard's entity pages, when the data is the public site's.
     *
     * @return the site's root URL ending in {@code /}, or an empty string when there is none
     */
    String siteUrl();
}
