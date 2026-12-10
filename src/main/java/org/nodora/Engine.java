package org.nodora;

import java.util.Map;
import java.util.Objects;

/**
 * Compiles and evaluates rulesets, with the built-in functions and the custom
 * functions registered in it, which other engines do not see. Most applications
 * need a single engine.
 *
 * <pre>{@code
 * try (Engine engine = new Engine()) {
 *     Ruleset ruleset = engine.compile("rule R { out ok = input.age >= 18 }");
 *     try (Evaluator evaluator = engine.createEvaluator(ruleset)) {
 *         EvaluationResult result = evaluator.evaluate("R", input);
 *     }
 * }
 * }</pre>
 *
 * <p>The engine holds a handle into native memory, which is released when it is
 * closed. Evaluators created by an engine keep working after it is closed.
 *
 * <p>Engines are thread-safe.
 */
public final class Engine implements AutoCloseable {
    final NativeHandle handle;
    private final FunctionTable functions = new FunctionTable();

    public Engine() {
        handle = new NativeHandle(this, NativeMethods.NodoraNewEngine(), NativeMethods::NodoraDestroyEngine);
    }

    /**
     * Registers a custom function that rulesets can call. Register functions
     * before compiling the rulesets that use them.
     *
     * @param spec the function's name and signature
     * @param function the implementation
     * @return this engine
     * @throws NodoraException if the engine already has a function of that name,
     *     including a built-in one
     * @throws IllegalStateException if this engine is closed
     */
    public Engine register(FunctionSpec spec, HostFunction function) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(function, "function");
        ensureOpen();

        byte[] specJson = NativeMethods.toCString(spec.toJson());
        long functionId = functions.add(function);
        try {
            Bridge.call(() -> NativeMethods.NodoraEngineRegisterFunction(
                    handle.id(), specJson, functionId, FunctionTable.CALLBACK));
        } catch (RuntimeException | Error e) {
            functions.remove(functionId);
            throw e;
        } finally {
            keepReachable();
        }
        return this;
    }

    /**
     * Compiles Nodora source into a {@link Ruleset}.
     *
     * @param source the Nodora source to compile
     * @throws NodoraException if the source fails to compile
     * @throws IllegalStateException if this engine is closed
     */
    public Ruleset compile(String source) {
        return compile(source, null);
    }

    /**
     * Compiles Nodora source into a {@link Ruleset}, with the schemas that its
     * rules' input can be declared with ({@code rule R for Applicant { ... }}).
     * The ruleset keeps the schemas it uses, and its evaluators reject input
     * that does not match them.
     *
     * <pre>{@code
     * Map<String, String> schemas = Map.of("app.schema", "Applicant { age: number }");
     * Ruleset ruleset = engine.compile("rule R for Applicant { out ok = input.age >= 18 }", schemas);
     * }</pre>
     *
     * @param source the Nodora source to compile
     * @param schemas schema sources by name, which appears in error messages;
     *     errors are reported in the map's iteration order. May be null or empty.
     * @throws NodoraException if the source or a schema fails to compile
     * @throws IllegalStateException if this engine is closed
     */
    public Ruleset compile(String source, Map<String, String> schemas) {
        byte[] src = NativeMethods.toCString(Objects.requireNonNull(source, "source"));
        byte[] schemasJson = schemas == null || schemas.isEmpty() ? null : NativeMethods.toCString(schemasJson(schemas));
        ensureOpen();
        try {
            return new Ruleset(Bridge.call(
                    () -> NativeMethods.NodoraEngineCompileWithSchemas(handle.id(), src, schemasJson)));
        } finally {
            keepReachable();
        }
    }

    private static String schemasJson(Map<String, String> schemas) {
        for (Map.Entry<String, String> schema : schemas.entrySet()) {
            Objects.requireNonNull(schema.getKey(), "schema name");
            Objects.requireNonNull(schema.getValue(), () -> "schema \"" + schema.getKey() + "\"");
        }
        return Json.write(schemas);
    }

    /**
     * Builds a reusable evaluator for {@code ruleset}. The returned evaluator
     * owns a native handle and must be closed when no longer needed.
     *
     * @throws NodoraException if the ruleset is malformed
     * @throws IllegalStateException if this engine is closed
     */
    public Evaluator createEvaluator(Ruleset ruleset) {
        byte[] rulesetJson = NativeMethods.toCString(Objects.requireNonNull(ruleset, "ruleset").toJson());
        ensureOpen();
        try {
            return new Evaluator(functions, Bridge.callForHandle(
                    () -> NativeMethods.NodoraEngineNewEvaluator(handle.id(), rulesetJson)));
        } finally {
            keepReachable();
        }
    }

    /** Releases the native handle. Closing more than once has no effect. */
    @Override
    public void close() {
        handle.release();
    }

    private void ensureOpen() {
        if (handle.isReleased()) {
            throw new IllegalStateException("engine is closed");
        }
    }

    // Called after a native call, so the handle cannot be reclaimed under it
    // (Reference.reachabilityFence needs Java 9).
    private void keepReachable() {
        synchronized (this) {
        }
    }
}
