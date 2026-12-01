package org.nodora;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

/** The type of an argument or result in a {@link FunctionSpec}. */
public final class Type {
    public static final Type STRING = new Type("string");
    public static final Type NUMBER = new Type("number");
    public static final Type BOOL = new Type("bool");
    public static final Type OBJECT = new Type("object");
    public static final Type ANY = new Type("any");

    private final String name;

    private Type(String name) {
        this.name = name;
    }

    /** An array of {@code element}. */
    public static Type arrayOf(Type element) {
        return new Type("array<" + Objects.requireNonNull(element, "element") + ">");
    }

    /** Any one of {@code types}. */
    public static Type anyOf(Type... types) {
        if (types.length == 0) {
            throw new IllegalArgumentException("no types given");
        }
        return new Type(Arrays.stream(types)
                .map(t -> Objects.requireNonNull(t, "types").name)
                .collect(Collectors.joining("|")));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Type && name.equals(((Type) o).name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    /** For example {@code array<string|number>}. */
    @Override
    public String toString() {
        return name;
    }
}
