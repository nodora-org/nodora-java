package org.nodora;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class SignalDispatcherTest {
    private static final Engine ENGINE = new Engine();

    private static EmittedSignal signal(String name, Object... args) {
        return new EmittedSignal(name, new ObjectMapper().convertValue(
                args, new TypeReference<List<JsonNode>>() { }));
    }

    private static EvaluationResult result(EmittedSignal... signals) {
        return new EvaluationResult(null, Arrays.asList(signals));
    }

    @Test
    void routesEngineSignals() {
        Ruleset ruleset = ENGINE.compile(
                "signal Greet(name)\n"
                + "signal Ping()\n"
                + "rule R {\n emit Greet(input.name)\n emit Ping()\n }");
        List<String> seen = new ArrayList<>();
        SignalDispatcher signals = new SignalDispatcher();
        signals.on("Greet", s -> seen.add("greet:" + s.arg(0, String.class)));
        signals.onAny(s -> seen.add("any:" + s.getName() + s.getArgs().size()));

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            EvaluationResult result = evaluator.evaluate("R", Collections.singletonMap("name", "Alice"));
            assertEquals(3, signals.dispatch(result));
        }
        assertEquals(Arrays.asList("greet:Alice", "any:Greet1", "any:Ping0"), seen);
    }

    @Test
    void namedHandlersRunInOrderBeforeCatchAll() {
        List<String> seen = new ArrayList<>();
        SignalDispatcher signals = new SignalDispatcher();
        signals.onAny(s -> seen.add("any"));
        signals.on("A", s -> seen.add("first"));
        signals.on("A", s -> seen.add("second"));

        assertEquals(4, signals.dispatch(result(signal("A"), signal("B"))));
        assertEquals(Arrays.asList("first", "second", "any", "any"), seen);
    }

    @Test
    void closingASubscriptionUnsubscribesOnlyThatOne() {
        List<String> seen = new ArrayList<>();
        Consumer<EmittedSignal> handler = s -> seen.add(s.getName());
        SignalDispatcher signals = new SignalDispatcher();
        SignalDispatcher.Subscription first = signals.on("A", handler);
        signals.on("A", handler);
        SignalDispatcher.Subscription any = signals.onAny(handler);

        assertEquals(3, signals.dispatch(result(signal("A"))));
        first.close();
        first.close();
        any.close();
        assertEquals(1, signals.dispatch(result(signal("A"))));
    }

    @Test
    void handlerMayUnsubscribeDuringDispatch() {
        SignalDispatcher signals = new SignalDispatcher();
        SignalDispatcher.Subscription[] self = new SignalDispatcher.Subscription[1];
        self[0] = signals.on("A", s -> self[0].close());

        assertEquals(1, signals.dispatch(result(signal("A"), signal("A"))));
    }

    @Test
    void readsTypedArguments() {
        EmittedSignal s = signal("S", 5, "text", Arrays.asList("a", "b"), 1.5, null);

        assertEquals(5, s.arg(0, Integer.class));
        assertEquals(5, s.arg(0, int.class));
        assertEquals("text", s.arg(1, String.class));
        assertEquals(Arrays.asList("a", "b"), s.arg(2, new TypeReference<List<String>>() { }));
        assertEquals(1.5, s.arg(3, Double.class));
        assertEquals(null, s.arg(4, String.class));
    }

    @Test
    void rejectsWrongArgumentTypesAndPositions() {
        EmittedSignal s = signal("S", 5, "42", 1.5, null);

        assertThrows(NodoraException.class, () -> s.arg(0, String.class));
        assertThrows(NodoraException.class, () -> s.arg(1, Integer.class));
        assertThrows(NodoraException.class, () -> s.arg(2, Integer.class));
        assertThrows(NodoraException.class, () -> s.arg(3, int.class));
        assertThrows(IndexOutOfBoundsException.class, () -> s.arg(-1, String.class));
        IndexOutOfBoundsException e = assertThrows(IndexOutOfBoundsException.class,
                () -> s.arg(4, String.class));
        assertTrue(e.getMessage().contains("has 4 argument(s)"), e.getMessage());
    }

    @Test
    void nullCollectionsAreEmpty() {
        assertEquals(0, new SignalDispatcher().dispatch(new EvaluationResult(null, null)));
        assertTrue(new EmittedSignal("A", null).getArgs().isEmpty());
    }

    @Test
    void rejectsNulls() {
        SignalDispatcher signals = new SignalDispatcher();
        assertThrows(NullPointerException.class, () -> signals.on(null, s -> { }));
        assertThrows(NullPointerException.class, () -> signals.on("A", null));
        assertThrows(NullPointerException.class, () -> signals.onAny(null));
        assertThrows(NullPointerException.class, () -> signals.dispatch(null));
    }
}
