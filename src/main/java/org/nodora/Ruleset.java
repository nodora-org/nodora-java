package org.nodora;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/**
 * A compiled Nodora ruleset. Holds the optimized intermediate representation
 * (NIR) produced by {@link Engine#compile}, and is evaluated with
 * {@link Engine#createEvaluator}.
 *
 * <p>A ruleset refers to functions by name. Their implementations are those of
 * the engine it is evaluated with.
 *
 * <p>Rulesets are immutable and safe to share between threads.
 */
public final class Ruleset {
    private final JsonNode value;

    Ruleset(JsonNode value) {
        this.value = value;
    }

    /**
     * Loads a precompiled ruleset (for example the output of
     * {@code nodora compile}) without recompiling the source.
     *
     * @throws NodoraException if {@code json} is not valid JSON
     */
    public static Ruleset fromJson(String json) {
        Objects.requireNonNull(json, "json");
        try {
            return new Ruleset(Json.parse(json));
        } catch (JsonProcessingException e) {
            throw new NodoraException("malformed ruleset JSON: " + e.getMessage(), e);
        }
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
}
