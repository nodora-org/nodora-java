package org.nodora;

/**
 * The implementation of a custom function, see {@link Engine#register}.
 *
 * <p>Functions are called on the thread that evaluates the rule, possibly on
 * several threads at once. They may evaluate other rules.
 */
@FunctionalInterface
public interface HostFunction {
    /** Returned by a function to produce {@code undefined} rather than {@code null}. */
    Object UNDEFINED = new Object() {
        @Override
        public String toString() {
            return "undefined";
        }
    };

    /**
     * Calls the function.
     *
     * @return the result, which is serialized to JSON with Jackson. It is not
     *     checked against the declared return type.
     * @throws Exception to fail the evaluation; it becomes the cause of the
     *     {@link NodoraException}
     */
    Object call(Arguments args) throws Exception;
}
