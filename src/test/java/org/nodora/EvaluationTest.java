package org.nodora;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class EvaluationTest {
    private static final Engine ENGINE = new Engine();

    private static Map<String, Object> input(String key, Object value) {
        return Collections.singletonMap(key, value);
    }

    @Test
    void compilesAndEvaluatesABasicRule() {
        Ruleset ruleset = ENGINE.compile("rule AdultCheck { out is_adult = input.age >= 18 }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            EvaluationResult adult = evaluator.evaluate("AdultCheck", input("age", 21));
            assertTrue(adult.getOutputs().get("is_adult").booleanValue());

            EvaluationResult minor = evaluator.evaluate("AdultCheck", input("age", 12));
            assertFalse(minor.getOutputs().get("is_adult").booleanValue());
        }
    }

    @Test
    void reusesOneEvaluatorAcrossInputs() {
        Ruleset ruleset = ENGINE.compile("rule Total { out doubled = input.n * 2 }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            for (int n = 0; n < 5; n++) {
                EvaluationResult r = evaluator.evaluate("Total", input("n", n));
                assertEquals(n * 2, r.getOutputs().get("doubled").intValue());
            }
        }
    }

    @Test
    void emitsSignals() {
        Ruleset ruleset = ENGINE.compile(
                "signal Greet(name)\n"
                + "rule Hello { emit Greet(input.name) }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            EvaluationResult result = evaluator.evaluate("Hello", input("name", "world"));

            assertEquals(1, result.getEmittedSignals().size());
            EmittedSignal signal = result.getEmittedSignals().get(0);
            assertEquals("Greet", signal.getName());
            assertEquals("world", signal.getArgs().get(0).textValue());
        }
    }

    @Test
    void noSignalWhenConditionFalse() {
        Ruleset ruleset = ENGINE.compile(
                "signal Alarm(level)\n"
                + "rule Guard { emit Alarm(\"hot\") when input.hot }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            assertTrue(evaluator.evaluate("Guard", input("hot", false)).getEmittedSignals().isEmpty());
            assertEquals(1, evaluator.evaluate("Guard", input("hot", true)).getEmittedSignals().size());
        }
    }

    @Test
    void compileErrorIsReported() {
        assertThrows(NodoraException.class, () -> ENGINE.compile("rule Broken { out x = }"));
    }

    @Test
    void roundtripsRulesetJson() {
        String json = ENGINE.compile("rule R { out v = 1 + 2 }").toJson();

        Ruleset reloaded = Ruleset.fromJson(json);
        assertEquals(json, reloaded.toJson());
        try (Evaluator evaluator = ENGINE.createEvaluator(reloaded)) {
            EvaluationResult result = evaluator.evaluate("R", Collections.emptyMap());
            assertEquals(3, result.getOutputs().get("v").intValue());
        }
    }

    @Test
    void toJsonNodeIsACopy() {
        Ruleset ruleset = ENGINE.compile("rule R { out v = 1 }");
        String before = ruleset.toJson();
        ((ObjectNode) ruleset.toJsonNode()).removeAll();
        assertEquals(before, ruleset.toJson());
    }

    @Test
    void fromJsonRejectsMalformedJson() {
        assertThrows(NodoraException.class, () -> Ruleset.fromJson("{"));
        assertThrows(NodoraException.class, () -> Ruleset.fromJson(""));
        assertThrows(NodoraException.class, () -> Ruleset.fromJson("{} {}"));
        assertThrows(NullPointerException.class, () -> Ruleset.fromJson(null));
    }

    @Test
    void fromJsonPreservesNumbersExactly() {
        String json = "{\"a\":1.10,\"b\":12345678901234567890123,\"c\":0.1234567890123456789}";
        assertEquals(json, Ruleset.fromJson(json).toJson());
    }

    public static final class Person {
        private final int age;

        Person(int age) {
            this.age = age;
        }

        public int getAge() {
            return age;
        }
    }

    @Test
    void acceptsEveryInputForm() throws Exception {
        Ruleset ruleset = ENGINE.compile("rule R { out v = input.age }");
        JsonNode node = new ObjectMapper().readTree("{\"age\":21}");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            assertEquals(21, evaluator.evaluate("R", input("age", 21)).getOutputs().get("v").intValue());
            assertEquals(21, evaluator.evaluate("R", new Person(21)).getOutputs().get("v").intValue());
            assertEquals(21, evaluator.evaluate("R", node).getOutputs().get("v").intValue());
            assertEquals(21, evaluator.evaluateJson("R", "{\"age\":21}").getOutputs().get("v").intValue());
        }
    }

    @Test
    void nullInputIsAnEmptyObject() {
        Ruleset ruleset = ENGINE.compile("rule R { out v = 1 }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            assertEquals(1, evaluator.evaluate("R", null).getOutputs().get("v").intValue());
            assertEquals(1, evaluator.evaluate("R", (Object) null).getOutputs().get("v").intValue());
            assertEquals(1, evaluator.evaluateJson("R", null).getOutputs().get("v").intValue());
        }
    }

    @Test
    void serializesDatesAsIsoStringsAndKeepsUnicode() {
        Ruleset ruleset = ENGINE.compile("rule R { out v = input.x }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            Instant instant = Instant.parse("2026-01-02T03:04:05Z");
            assertEquals("2026-01-02T03:04:05Z",
                    evaluator.evaluate("R", input("x", instant)).getOutputs().get("v").textValue());
            String text = "čćž 日本 😀 \u0000 <&>";
            assertEquals(text, evaluator.evaluate("R", input("x", text)).getOutputs().get("v").textValue());
        }
    }

    @Test
    void reportsEvaluationErrors() {
        Ruleset ruleset = ENGINE.compile("rule R { out v = input.x }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            NodoraException e = assertThrows(NodoraException.class,
                    () -> evaluator.evaluate("Missing", null));
            assertTrue(e.getMessage().contains("rule not found"), e.getMessage());
            assertThrows(NodoraException.class, () -> evaluator.evaluateJson("R", "{"));
            assertThrows(NodoraException.class, () -> evaluator.evaluate("R", input("x", Double.NaN)));
            assertThrows(NullPointerException.class, () -> evaluator.evaluate(null, null));
            // A failed call leaves the evaluator usable.
            assertEquals(1, evaluator.evaluate("R", input("x", 1)).getOutputs().get("v").intValue());
        }
    }

    public static final class Pricing {
        public int total;
        public List<String> tags;
    }

    @Test
    void readsTypedOutputs() {
        Ruleset ruleset = ENGINE.compile(
                "rule R {\n out total = input.n * 2\n out tags = [\"a\", \"b\"]\n }");

        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            EvaluationResult result = evaluator.evaluate("R", input("n", 4));

            assertEquals(8, result.output("total", Integer.class));
            assertEquals(Arrays.asList("a", "b"),
                    result.output("tags", new TypeReference<List<String>>() { }));
            Pricing pricing = result.outputsAs(Pricing.class);
            assertEquals(8, pricing.total);
            assertEquals(Arrays.asList("a", "b"), pricing.tags);

            assertThrows(NodoraException.class, () -> result.output("total", String.class));
            assertThrows(NoSuchElementException.class, () -> result.output("nope", String.class));
            assertEquals(result, evaluator.evaluate("R", input("n", 4)));
        }
    }

    @Test
    void rejectsInteriorNul() {
        assertThrows(NodoraException.class, () -> ENGINE.compile("rule R { out v = 1 }\0garbage"));
    }

    @Test
    void closedEvaluatorCannotBeUsed() {
        Evaluator evaluator = ENGINE.createEvaluator(ENGINE.compile("rule R { out v = 1 }"));
        evaluator.close();
        evaluator.close();
        assertThrows(IllegalStateException.class, () -> evaluator.evaluate("R", null));
    }

    @Test
    void abandonedEvaluatorsAreReclaimed() throws Exception {
        Ruleset ruleset = ENGINE.compile("rule R { out v = 1 }");
        int before = NativeHandle.liveCount();
        for (int i = 0; i < 50; i++) {
            ENGINE.createEvaluator(ruleset);
        }
        for (int i = 0; i < 50 && NativeHandle.liveCount() > before; i++) {
            System.gc();
            Thread.sleep(20);
            ENGINE.createEvaluator(ruleset).close();
        }
        assertTrue(NativeHandle.liveCount() <= before, "live: " + NativeHandle.liveCount());
    }

    @Test
    void evaluatesConcurrently() throws Exception {
        Ruleset ruleset = ENGINE.compile("rule R { out v = input.n * 2 }");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try (Evaluator evaluator = ENGINE.createEvaluator(ruleset)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                int base = t * 1000;
                futures.add(pool.submit(() -> {
                    for (int n = base; n < base + 500; n++) {
                        EvaluationResult r = evaluator.evaluate("R", input("n", n));
                        assertEquals(n * 2, r.getOutputs().get("v").intValue());
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // The JVM implements null checks and stack overflow detection with SIGSEGV
    // handlers, and the Go runtime inside the engine installs its own.
    @Test
    void jvmSignalHandlingSurvivesTheGoRuntime() {
        ENGINE.compile("rule R { out v = 1 }");
        for (int i = 0; i < 20_000; i++) {
            assertThrows(NullPointerException.class, () -> length(null));
        }
        for (int i = 0; i < 5; i++) {
            assertThrows(StackOverflowError.class, () -> recurse(0));
        }
        ENGINE.compile("rule R { out v = 1 }");
    }

    private static int length(int[] array) {
        return array.length;
    }

    private static int recurse(int depth) {
        return recurse(depth + 1) + 1;
    }
}
