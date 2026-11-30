package org.nodora;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.Objects;

/**
 * Entry point for the Nodora engine. Use {@link #compile(String)} to compile
 * Nodora source into a reusable {@link Ruleset}.
 */
public final class Nodora {
    private Nodora() {
    }

    /**
     * Compiles Nodora source into a {@link Ruleset} ready to build evaluators
     * from.
     *
     * @param source the Nodora source to compile
     * @throws NodoraException if the source fails to compile
     */
    public static Ruleset compile(String source) {
        byte[] src = NativeMethods.toCString(Objects.requireNonNull(source, "source"));
        return new Ruleset(Engine.call(() -> NativeMethods.NodoraCompile(src)));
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
}
