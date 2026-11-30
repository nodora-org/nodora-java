package org.nodora;

/**
 * Thrown when the Nodora engine reports an error (for example a compile or
 * evaluation failure), when a value cannot be converted to or from JSON, or
 * when the binding cannot understand the engine's response.
 */
public final class NodoraException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public NodoraException(String message) {
        super(message);
    }

    public NodoraException(String message, Throwable cause) {
        super(message, cause);
    }
}
