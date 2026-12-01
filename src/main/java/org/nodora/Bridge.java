package org.nodora;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.jna.Pointer;
import java.util.function.Supplier;

/**
 * Bridges the raw JNA surface and the public API: it invokes a native function
 * that returns a <code>{"data": ...}</code> / <code>{"error": ...}</code> JSON
 * envelope as an owned C string, frees that string, and unwraps the envelope
 * into the inner {@code data} value.
 */
final class Bridge {
    private Bridge() {
    }

    static JsonNode call(Supplier<Pointer> invoke) {
        Pointer ptr = invoke.get();
        if (ptr == null) {
            throw new NodoraException("engine returned a null response");
        }

        String json;
        try {
            json = ptr.getString(0, "UTF-8");
        } finally {
            NativeMethods.NodoraFree(ptr);
        }

        JsonNode root;
        try {
            root = Json.parse(json);
        } catch (JsonProcessingException e) {
            throw new NodoraException("malformed response from engine: " + e.getMessage(), e);
        }

        JsonNode error = root.get("error");
        if (error != null && error.isTextual()) {
            throw new NodoraException(error.textValue());
        }

        JsonNode data = root.get("data");
        if (data == null) {
            throw new NodoraException("malformed response from engine: missing `data` field");
        }
        return data;
    }

    /** Like {@link #call}, for functions that return a handle. */
    static long callForHandle(Supplier<Pointer> invoke) {
        JsonNode data = call(invoke);
        if (!data.isIntegralNumber() || !data.canConvertToLong()) {
            throw new NodoraException("malformed response from engine: expected a handle");
        }
        return data.longValue();
    }
}
