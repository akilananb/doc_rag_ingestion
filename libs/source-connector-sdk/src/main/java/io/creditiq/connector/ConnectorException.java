package io.creditiq.connector;

/** Thrown by SourceConnector.fetch when a document cannot be retrieved. */
public class ConnectorException extends Exception {

    public ConnectorException(String message) {
        super(message);
    }

    public ConnectorException(String message, Throwable cause) {
        super(message, cause);
    }
}
