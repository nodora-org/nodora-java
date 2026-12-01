package org.nodora;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;

/** The positional arguments of a call to a {@link HostFunction}. */
public final class Arguments {
    private final JsonNode values;

    Arguments(JsonNode values) {
        this.values = values;
    }

    /** The number of arguments. Optional ones that were left out do not count. */
    public int size() {
        return values.size();
    }

    /** Whether there is an argument at {@code index}, other than {@code null}. */
    public boolean has(int index) {
        return values.hasNonNull(index);
    }

    /**
     * The argument at {@code index} as a JSON value.
     *
     * @throws IndexOutOfBoundsException if {@code index} is not a valid argument
     *     position
     */
    public JsonNode get(int index) {
        JsonNode value = values.get(index);
        if (value == null) {
            throw new IndexOutOfBoundsException("index " + index + ": got " + size() + " argument(s)");
        }
        return value;
    }

    /**
     * Reads the argument at {@code index} as {@code type}.
     *
     * @throws IndexOutOfBoundsException if {@code index} is not a valid argument
     *     position
     * @throws NodoraException if the argument cannot be read as {@code type}
     */
    public <T> T get(int index, Class<T> type) {
        return convert(index, Json.MAPPER.constructType(type));
    }

    /**
     * Like {@link #get(int, Class)}, for generic types:
     * <code>args.get(0, new TypeReference&lt;List&lt;String&gt;&gt;() {})</code>.
     *
     * @throws IndexOutOfBoundsException if {@code index} is not a valid argument
     *     position
     * @throws NodoraException if the argument cannot be read as {@code type}
     */
    public <T> T get(int index, TypeReference<T> type) {
        return convert(index, Json.MAPPER.constructType(type));
    }

    private <T> T convert(int index, JavaType type) {
        return Json.convert(get(index), type, "argument " + index);
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
