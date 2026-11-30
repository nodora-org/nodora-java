package org.nodora;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** A signal emitted by a rule, with its positional arguments. */
public final class EmittedSignal {
    private final String name;
    private final List<JsonNode> args;

    /** Creates a signal; {@code null} args are treated as empty. */
    @JsonCreator
    public EmittedSignal(
            @JsonProperty("name") String name,
            @JsonProperty("args") List<JsonNode> args) {
        this.name = name;
        this.args = args == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(args));
    }

    /** The signal's declared name. */
    @JsonProperty("name")
    public String getName() {
        return name;
    }

    /** The positional arguments passed to {@code emit}. */
    @JsonProperty("args")
    public List<JsonNode> getArgs() {
        return args;
    }

    /**
     * Deserializes the positional argument at {@code index} to {@code type}, so
     * handlers can read signal arguments without touching {@link JsonNode}
     * directly.
     *
     * @throws IndexOutOfBoundsException if {@code index} is not a valid argument
     *     position
     * @throws NodoraException if the argument cannot be read as {@code type}
     */
    public <T> T arg(int index, Class<T> type) {
        return convert(index, Json.MAPPER.constructType(type));
    }

    /**
     * Like {@link #arg(int, Class)}, for generic types:
     * <code>signal.arg(0, new TypeReference&lt;List&lt;String&gt;&gt;() {})</code>.
     *
     * @throws IndexOutOfBoundsException if {@code index} is not a valid argument
     *     position
     * @throws NodoraException if the argument cannot be read as {@code type}
     */
    public <T> T arg(int index, TypeReference<T> type) {
        return convert(index, Json.MAPPER.constructType(type));
    }

    private <T> T convert(int index, JavaType type) {
        if (index < 0 || index >= args.size()) {
            throw new IndexOutOfBoundsException(
                    "index " + index + ": signal '" + name + "' has " + args.size() + " argument(s)");
        }
        return Json.convert(args.get(index), type, "argument " + index + " of signal '" + name + "'");
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EmittedSignal
                && Objects.equals(name, ((EmittedSignal) o).name)
                && args.equals(((EmittedSignal) o).args);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, args);
    }

    /** For example {@code Greet("Alice", 3)}. */
    @Override
    public String toString() {
        return name + args.stream().map(String::valueOf).collect(Collectors.joining(", ", "(", ")"));
    }
}
