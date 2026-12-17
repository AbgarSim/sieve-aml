package dev.sieve.store;

/**
 * A request the stores refuse, with the HTTP status a server answers it with: 400 for bad input,
 * 404 for something that does not exist, 409 for a conflict with what is stored.
 */
public class StoreRequestException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Bad input. */
    public static final int BAD_REQUEST = 400;

    /** Something that does not exist. */
    public static final int NOT_FOUND = 404;

    /** A conflict with what is stored. */
    public static final int CONFLICT = 409;

    private final int status;

    /**
     * Creates the exception.
     *
     * @param status the HTTP status
     * @param message what is wrong, shown to the caller
     */
    public StoreRequestException(int status, String message) {
        super(message);
        this.status = status;
    }

    /**
     * The HTTP status a server answers with.
     *
     * @return the status
     */
    public int status() {
        return status;
    }
}
