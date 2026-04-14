package io.creditiq.staging;

/**
 * Thrown when a StagingStore operation fails.
 */
public class StagingException extends Exception {

    public StagingException(String message) {
        super(message);
    }

    public StagingException(String message, Throwable cause) {
        super(message, cause);
    }
}
