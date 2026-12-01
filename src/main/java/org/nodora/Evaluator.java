package org.nodora;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/**
 * A reusable evaluator bound to a compiled {@link Ruleset}. A single evaluator
 * can be used to run rules against many different inputs.
 *
 * <p>The evaluator holds a handle into the native engine. Always close it (or
 * use try-with-resources) so the native resources are released.
 *
 * <p>Evaluators may be used from several threads at once. Close one only after
 * its evaluations have finished.
 */
public final class Evaluator implements AutoCloseable {
    private final NativeHandle handle;

    // Keeps the functions alive, even if the engine is gone.
    private final FunctionTable functions;

    Evaluator(FunctionTable functions, long id) {
        this.functions = functions;
        handle = new NativeHandle(this, id, NativeMethods::NodoraDestroyEvaluator);
    }

    /**
     * Evaluates {@code rule} against {@code input}, which is serialized to JSON
     * with Jackson.
     *
     * @param rule the name of the rule to evaluate
     * @param input any serializable object (a map, a bean, ...) describing the
     *     rule input. Becomes the {@code input} object visible to the rule. May
     *     be {@code null}.
     * @throws NodoraException if the input cannot be serialized or evaluation
     *     fails. If a custom function threw an exception, it is the cause.
     * @throws IllegalStateException if this evaluator is closed
     */
    public EvaluationResult evaluate(String rule, Object input) {
        return evaluateJson(rule, input == null ? null : Json.write(input));
    }

    /**
     * Evaluates {@code rule} against an input supplied as a {@link JsonNode}.
     *
     * @throws NodoraException if evaluation fails
     * @throws IllegalStateException if this evaluator is closed
     */
    public EvaluationResult evaluate(String rule, JsonNode input) {
        return evaluate(rule, (Object) input);
    }

    /**
     * Evaluates {@code rule} against an input supplied as a raw JSON string.
     *
     * @throws NodoraException if evaluation fails
     * @throws IllegalStateException if this evaluator is closed
     */
    public EvaluationResult evaluateJson(String rule, String inputJson) {
        Objects.requireNonNull(rule, "rule");
        if (handle.isReleased()) {
            throw new IllegalStateException("evaluator is closed");
        }

        byte[] ruleC = NativeMethods.toCString(rule);
        byte[] inputC = NativeMethods.toCString(inputJson == null ? "{}" : inputJson);

        JsonNode data;
        try {
            data = FunctionTable.withFailures(() -> Bridge.call(
                    () -> NativeMethods.NodoraEvaluate(handle.id(), ruleC, inputC)));
        } finally {
            // Keeps `this` reachable for the duration of the native call, so the
            // handle cannot be reclaimed under it (Reference.reachabilityFence
            // needs Java 9).
            synchronized (this) {
            }
        }

        try {
            return Json.MAPPER.treeToValue(data, EvaluationResult.class);
        } catch (JsonProcessingException e) {
            throw new NodoraException("malformed response from engine: " + e.getMessage(), e);
        }
    }

    /** Releases the native handle. Closing more than once has no effect. */
    @Override
    public void close() {
        handle.release();
    }
}
