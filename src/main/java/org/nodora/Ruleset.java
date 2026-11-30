package org.nodora;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A compiled Nodora ruleset. Holds the optimized intermediate representation
 * (NIR) produced by the compiler and can build reusable {@link Evaluator}
 * instances from it.
 *
 * <p>Rulesets are immutable and safe to share between threads.
 */
public final class Ruleset {
    private final JsonNode value;

    Ruleset(JsonNode value) {
        this.value = value;
    }

    /**
     * The ruleset's compiled representation as a JSON value. Returns a copy:
     * changing it does not affect this ruleset.
     */
    public JsonNode toJsonNode() {
        return value.deepCopy();
    }

    /** Serializes the compiled ruleset back to JSON. */
    public String toJson() {
        return Json.write(value);
    }

    /**
     * Builds a reusable evaluator for this ruleset. The returned evaluator owns
     * a native handle and must be closed when no longer needed.
     */
    public Evaluator createEvaluator() {
        byte[] rulesetJson = NativeMethods.toCString(toJson());
        JsonNode data = Engine.call(() -> NativeMethods.NodoraNewEvaluator(rulesetJson));
        if (!data.isIntegralNumber() || !data.canConvertToLong()) {
            throw new NodoraException("malformed response from engine: expected evaluator handle");
        }
        return new Evaluator(data.longValue());
    }
}
