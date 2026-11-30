package org.nodora;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * The outcome of evaluating a single rule: its named outputs and any signals it
 * emitted.
 */
public final class EvaluationResult {
    private final Map<String, JsonNode> outputs;
    private final List<EmittedSignal> emittedSignals;

    /** Creates a result; a {@code null} collection is treated as empty. */
    @JsonCreator
    public EvaluationResult(
            @JsonProperty("outputs") Map<String, JsonNode> outputs,
            @JsonProperty("emitted_signals") List<EmittedSignal> emittedSignals) {
        this.outputs = outputs == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        this.emittedSignals = emittedSignals == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(emittedSignals));
    }

    /** Named outputs declared by the rule (its {@code out} bindings). */
    @JsonProperty("outputs")
    public Map<String, JsonNode> getOutputs() {
        return outputs;
    }

    /** Signals emitted during evaluation, in emission order. */
    @JsonProperty("emitted_signals")
    public List<EmittedSignal> getEmittedSignals() {
        return emittedSignals;
    }

    /**
     * Reads the output called {@code name} as {@code type}.
     *
     * @throws NoSuchElementException if the rule produced no such output
     * @throws NodoraException if the output cannot be read as {@code type}
     */
    public <T> T output(String name, Class<T> type) {
        return convert(name, Json.MAPPER.constructType(type));
    }

    /**
     * Like {@link #output(String, Class)}, for generic types:
     * <code>result.output("tags", new TypeReference&lt;List&lt;String&gt;&gt;() {})</code>.
     *
     * @throws NoSuchElementException if the rule produced no such output
     * @throws NodoraException if the output cannot be read as {@code type}
     */
    public <T> T output(String name, TypeReference<T> type) {
        return convert(name, Json.MAPPER.constructType(type));
    }

    /**
     * Binds all outputs to an object of {@code type}, one property per output.
     * Outputs without a matching property are ignored.
     *
     * @throws NodoraException if the outputs cannot be read as {@code type}
     */
    public <T> T outputsAs(Class<T> type) {
        JsonNode node = Json.MAPPER.valueToTree(outputs);
        return Json.convert(node, Json.MAPPER.constructType(type), "outputs");
    }

    private <T> T convert(String name, JavaType type) {
        JsonNode value = outputs.get(name);
        if (value == null) {
            throw new NoSuchElementException("no output '" + name + "'");
        }
        return Json.convert(value, type, "output '" + name + "'");
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof EvaluationResult
                && outputs.equals(((EvaluationResult) o).outputs)
                && emittedSignals.equals(((EvaluationResult) o).emittedSignals);
    }

    @Override
    public int hashCode() {
        return Objects.hash(outputs, emittedSignals);
    }

    @Override
    public String toString() {
        return "EvaluationResult{outputs=" + outputs + ", emittedSignals=" + emittedSignals + "}";
    }
}
