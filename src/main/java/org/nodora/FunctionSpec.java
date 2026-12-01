package org.nodora;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Objects;

/**
 * The name and signature of a custom function, see {@link Engine#register}.
 *
 * <pre>{@code
 * FunctionSpec.of("risk", "score")
 *     .arg("amount", Type.NUMBER)
 *     .optionalArg("country", Type.STRING)
 *     .returns(Type.NUMBER)
 * }</pre>
 *
 * <p>Specs are immutable: each method returns a new one.
 */
public final class FunctionSpec {
    private final ObjectNode json;

    private FunctionSpec(ObjectNode json) {
        this.json = json;
    }

    /** A function that rulesets call as {@code name(...)}. */
    public static FunctionSpec of(String name) {
        return of("", name);
    }

    /** A function that rulesets call as {@code namespace::name(...)}. */
    public static FunctionSpec of(String namespace, String name) {
        ObjectNode json = Json.MAPPER.createObjectNode();
        json.put("namespace", Objects.requireNonNull(namespace, "namespace"));
        json.put("name", Objects.requireNonNull(name, "name"));
        json.put("returnType", Type.ANY.toString());
        json.putArray("args");
        return new FunctionSpec(json);
    }

    /**
     * Adds a required argument. The function is not called if it is undefined:
     * the result is undefined as well.
     */
    public FunctionSpec arg(String name, Type type) {
        return withArg(name, type, true);
    }

    /** Adds an argument that may be left out. */
    public FunctionSpec optionalArg(String name, Type type) {
        return withArg(name, type, false);
    }

    /** Sets the type of the result, {@link Type#ANY} by default. */
    public FunctionSpec returns(Type type) {
        ObjectNode copy = json.deepCopy();
        copy.put("returnType", Objects.requireNonNull(type, "type").toString());
        return new FunctionSpec(copy);
    }

    private FunctionSpec withArg(String name, Type type, boolean required) {
        ObjectNode copy = json.deepCopy();
        ((ArrayNode) copy.get("args")).addObject()
                .put("name", Objects.requireNonNull(name, "name"))
                .put("type", Objects.requireNonNull(type, "type").toString())
                .put("required", required);
        return new FunctionSpec(copy);
    }

    String toJson() {
        return Json.write(json);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FunctionSpec && json.equals(((FunctionSpec) o).json);
    }

    @Override
    public int hashCode() {
        return json.hashCode();
    }

    /** The spec as JSON. */
    @Override
    public String toString() {
        return toJson();
    }
}
