package org.nodora;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

class EngineTest {
    private static final FunctionSpec ADD = FunctionSpec.of("host", "add")
            .arg("a", Type.NUMBER)
            .arg("b", Type.NUMBER)
            .returns(Type.NUMBER);

    /** An engine with a single function, {@code host::f(a?, b?)}. */
    private static Engine engineWith(HostFunction function) {
        return new Engine().register(
                FunctionSpec.of("host", "f").optionalArg("a", Type.ANY).optionalArg("b", Type.ANY), function);
    }

    private static EvaluationResult run(Engine engine, String out, Map<String, ?> input) {
        try (Evaluator evaluator = engine.createEvaluator(engine.compile("rule R { out r = " + out + " }"))) {
            return evaluator.evaluate("R", input);
        }
    }

    private static JsonNode eval(Engine engine, String out) {
        return run(engine, out, Collections.emptyMap()).getOutputs().get("r");
    }

    private static void await(String what, BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 100 && !condition.getAsBoolean(); i++) {
            System.gc();
            Thread.sleep(20);
            new Engine().close(); // reclaims abandoned handles
        }
        assertTrue(condition.getAsBoolean(), what);
    }

    @Test
    void callsFunctions() {
        try (Engine engine = new Engine()) {
            engine.register(ADD, args -> args.get(0, Double.class) + args.get(1, Double.class));
            Map<String, Object> input = new HashMap<>();
            input.put("x", 1.5);
            input.put("y", 2);
            assertEquals(3.5, run(engine, "host::add(input.x, input.y)", input).output("r", Double.class));
            assertEquals(6, eval(engine, "host::add(host::add(1, 2), 3)").intValue());
        }
    }

    @Test
    void coreNamespace() {
        try (Engine engine = new Engine().register(FunctionSpec.of("answer"), args -> 42)) {
            assertEquals(42, eval(engine, "answer()").intValue());
        }
    }

    @Test
    void readsArguments() throws Exception {
        List<Object> seen = new ArrayList<>();
        try (Engine engine = engineWith(args -> {
            seen.clear();
            seen.add(args.size());
            seen.add(args.has(0));
            seen.add(args.has(1));
            return args.size() == 0 ? null : args.get(0);
        })) {
            eval(engine, "host::f()");
            assertEquals(Arrays.asList(0, false, false), seen);
            eval(engine, "host::f(1)");
            assertEquals(Arrays.asList(1, true, false), seen);
            eval(engine, "host::f(null, 1)");
            assertEquals(Arrays.asList(2, false, true), seen);
            eval(engine, "host::f(input.missing, 1)");
            assertEquals(Arrays.asList(2, false, true), seen);
            eval(engine, "host::f(1, input.missing)");
            assertEquals(Arrays.asList(1, true, false), seen);

            String text = "čćž 日本 😀 \u0000 \" <&>";
            assertEquals(text, run(engine, "host::f(input.x)", Collections.singletonMap("x", text))
                    .output("r", String.class));
            assertEquals(Json.parse("{\"k\":[1,true,null,\"a\"]}"),
                    eval(engine, "host::f({\"k\": [1, true, null, \"a\"]})"));
        }
    }

    @Test
    void convertsArguments() {
        try (Engine engine = engineWith(args -> {
            List<String> list = args.get(0, new TypeReference<List<String>>() { });
            assertThrows(NodoraException.class, () -> args.get(0, String.class));
            assertThrows(IndexOutOfBoundsException.class, () -> args.get(1, String.class));
            assertThrows(IndexOutOfBoundsException.class, () -> args.get(-1));
            return String.join("-", list);
        })) {
            assertEquals("a-b", eval(engine, "host::f([\"a\", \"b\"])").textValue());
        }
    }

    public static final class Score {
        public final int value = 7;
        public final List<String> reasons = Collections.singletonList("new");
    }

    @Test
    void serializesResults() throws Exception {
        try (Engine engine = engineWith(args -> new Score())) {
            assertEquals(Json.parse("{\"value\":7,\"reasons\":[\"new\"]}"), eval(engine, "host::f()"));
            Ruleset ruleset = engine.compile("rule R {\n score = host::f()\n out r = score.value + 1\n }");
            try (Evaluator evaluator = engine.createEvaluator(ruleset)) {
                assertEquals(8, evaluator.evaluate("R", null).output("r", Integer.class));
            }
        }
        try (Engine engine = engineWith(args -> null)) {
            assertTrue(eval(engine, "host::f()").isNull());
        }
        try (Engine engine = engineWith(args -> HostFunction.UNDEFINED)) {
            assertNull(eval(engine, "host::f()"));
            assertEquals(false, eval(engine, "is_defined(host::f())").booleanValue());
        }
        try (Engine engine = engineWith(args -> Double.NaN)) {
            assertThrows(NodoraException.class, () -> eval(engine, "host::f()"));
        }
    }

    @Test
    void undefinedRequiredArgumentsSkipTheCall() {
        AtomicInteger calls = new AtomicInteger();
        try (Engine engine = new Engine().register(ADD, args -> calls.incrementAndGet())) {
            assertNull(eval(engine, "host::add(input.missing, 1)"));
            assertEquals(0, calls.get());
        }
    }

    @Test
    void exceptionsFailTheEvaluation() {
        IOException failure = new IOException("boom");
        try (Engine engine = engineWith(args -> {
            throw failure;
        })) {
            NodoraException e = assertThrows(NodoraException.class, () -> eval(engine, "host::f()"));
            assertTrue(e.getMessage().contains("host::f: boom"), e.getMessage());
            assertSame(failure, e.getCause());

            // not carried over to an unrelated failure
            e = assertThrows(NodoraException.class, () -> {
                try (Evaluator evaluator = engine.createEvaluator(engine.compile("rule R { out v = 1 }"))) {
                    evaluator.evaluate("Missing", null);
                }
            });
            assertNull(e.getCause());
        }
        try (Engine engine = engineWith(args -> {
            throw new IllegalStateException();
        })) {
            NodoraException e = assertThrows(NodoraException.class, () -> eval(engine, "host::f()"));
            assertTrue(e.getMessage().contains("java.lang.IllegalStateException"), e.getMessage());
        }
    }

    @Test
    void errorsPropagate() {
        AssertionError error = new AssertionError("boom");
        try (Engine engine = engineWith(args -> {
            throw error;
        })) {
            assertSame(error, assertThrows(AssertionError.class, () -> eval(engine, "host::f()")));
        }
        try (Engine engine = engineWith(args -> recurse(0))) {
            assertThrows(StackOverflowError.class, () -> eval(engine, "host::f()"));
            assertThrows(StackOverflowError.class, () -> eval(engine, "host::f()"));
        }
    }

    private static int recurse(int depth) {
        return recurse(depth + 1) + 1;
    }

    @Test
    void functionsMayEvaluate() {
        try (Engine engine = new Engine()) {
            engine.register(ADD, args -> args.get(0, Integer.class) + args.get(1, Integer.class));
            engine.register(FunctionSpec.of("host", "nested"), args -> eval(engine, "host::add(20, 22)"));
            engine.register(FunctionSpec.of("host", "recovers"), args -> {
                assertThrows(NodoraException.class, () -> eval(engine, "host::fails()"));
                return "recovered";
            });
            RuntimeException failure = new RuntimeException("inner");
            engine.register(FunctionSpec.of("host", "fails"), args -> {
                throw failure;
            });
            engine.register(FunctionSpec.of("host", "rethrows"), args -> eval(engine, "host::fails()"));

            assertEquals(42, eval(engine, "host::nested()").intValue());
            assertEquals("recovered", eval(engine, "host::recovers()").textValue());
            NodoraException e = assertThrows(NodoraException.class, () -> eval(engine, "host::rethrows()"));
            assertSame(failure, e.getCause().getCause());
        }
    }

    @Test
    void typeChecksCalls() {
        FunctionSpec spec = FunctionSpec.of("host", "f")
                .arg("a", Type.arrayOf(Type.anyOf(Type.STRING, Type.NUMBER)))
                .optionalArg("b", Type.BOOL)
                .returns(Type.STRING);
        try (Engine engine = new Engine().register(spec, args -> "ok")) {
            assertEquals("ok", eval(engine, "host::f([\"a\", 1])").textValue());
            assertEquals("ok", eval(engine, "host::f([], true)").textValue());
            assertThrows(NodoraException.class, () -> eval(engine, "host::f()"));
            assertThrows(NodoraException.class, () -> eval(engine, "host::f(\"a\")"));
            assertThrows(NodoraException.class, () -> eval(engine, "host::f([], 1)"));
            assertThrows(NodoraException.class, () -> eval(engine, "host::f([]) + 1"));
        }
    }

    @Test
    void specsAreImmutable() {
        FunctionSpec base = FunctionSpec.of("f");
        String before = base.toString();
        FunctionSpec full = base.arg("a", Type.OBJECT).optionalArg("b", Type.ANY).returns(Type.BOOL);
        assertEquals(before, base.toString());
        assertEquals("{\"namespace\":\"\",\"name\":\"f\",\"returnType\":\"bool\",\"args\":["
                + "{\"name\":\"a\",\"type\":\"object\",\"required\":true},"
                + "{\"name\":\"b\",\"type\":\"any\",\"required\":false}]}", full.toString());
        assertEquals(full, base.arg("a", Type.OBJECT).optionalArg("b", Type.ANY).returns(Type.BOOL));
        assertEquals("array<string|number>", Type.arrayOf(Type.anyOf(Type.STRING, Type.NUMBER)).toString());
        assertThrows(IllegalArgumentException.class, Type::anyOf);
    }

    @Test
    void rejectsInvalidRegistrations() {
        int before = FunctionTable.liveCount();
        try (Engine engine = new Engine().register(ADD, args -> 1)) {
            assertThrows(NodoraException.class, () -> engine.register(ADD, args -> 2));
            assertThrows(NodoraException.class,
                    () -> engine.register(FunctionSpec.of("math", "abs"), args -> 2));
            assertThrows(NodoraException.class, () -> engine.register(FunctionSpec.of(""), args -> 2));
            assertThrows(NullPointerException.class, () -> engine.register(ADD, null));
            assertThrows(NullPointerException.class, () -> engine.register(null, args -> 2));
            assertEquals(1, eval(engine, "host::add(1, 1)").intValue());
        }
        assertTrue(FunctionTable.liveCount() <= before + 1);
    }

    @Test
    void functionsAreNotCalledWhileCompiling() {
        AtomicInteger calls = new AtomicInteger();
        try (Engine engine = new Engine().register(ADD, args -> calls.incrementAndGet())) {
            engine.compile("rule R { out r = host::add(1, 2) }");
            assertEquals(0, calls.get());
        }
    }

    @Test
    void enginesAreIsolated() {
        try (Engine a = engineWith(args -> "a"); Engine b = engineWith(args -> "b"); Engine none = new Engine()) {
            assertEquals("a", eval(a, "host::f()").textValue());
            assertEquals("b", eval(b, "host::f()").textValue());
            assertEquals("a", eval(a, "host::f()").textValue());
            NodoraException e = assertThrows(NodoraException.class, () -> eval(none, "host::f()"));
            assertTrue(e.getMessage().contains("undefined function 'host::f'"), e.getMessage());
            assertEquals(1, eval(none, "math::abs(-1)").intValue());
        }
    }

    @Test
    void evaluatingEngineProvidesTheFunctions() {
        try (Engine real = engineWith(args -> "real"); Engine fake = engineWith(args -> "fake")) {
            Ruleset ruleset = real.compile("rule R { out r = host::f() }");
            try (Evaluator a = real.createEvaluator(ruleset);
                    Evaluator b = fake.createEvaluator(Ruleset.fromJson(ruleset.toJson()))) {
                assertEquals("real", a.evaluate("R", null).output("r", String.class));
                assertEquals("fake", b.evaluate("R", null).output("r", String.class));
                assertEquals("real", a.evaluate("R", null).output("r", String.class));
            }
        }
    }

    private static final Map<String, String> SCHEMAS =
            Collections.singletonMap("test.schema", "T { x: number, u: U }\nU { y: string }");

    @Test
    void compilesWithSchemas() {
        try (Engine engine = new Engine()) {
            Ruleset ruleset = engine.compile("rule R for T { out r = input.u.y }", SCHEMAS);
            try (Evaluator evaluator = engine.createEvaluator(Ruleset.fromJson(ruleset.toJson()))) {
                Map<String, Object> input = new HashMap<>();
                input.put("x", 1);
                input.put("u", Collections.singletonMap("y", "ok"));
                assertEquals("ok", evaluator.evaluate("R", input).output("r", String.class));

                NodoraException e = assertThrows(NodoraException.class,
                        () -> evaluator.evaluate("R", Collections.singletonMap("x", "1")));
                assertEquals("input does not match schema T:\n"
                        + "  input.u: missing required field\n"
                        + "  input.x: expected number, got string", e.getMessage());
            }
        }
    }

    @Test
    void schemaErrors() {
        try (Engine engine = new Engine()) {
            String typed = "rule R for T { out r = input.x }";
            for (Map<String, String> none : Arrays.asList(null, Collections.<String, String>emptyMap())) {
                NodoraException e = assertThrows(NodoraException.class, () -> engine.compile(typed, none));
                assertTrue(e.getMessage().contains("no schema was provided"), e.getMessage());
            }

            NodoraException e = assertThrows(NodoraException.class,
                    () -> engine.compile("rule R for T { out r = input.z }", SCHEMAS));
            assertTrue(e.getMessage().contains("unknown property 'z' on 'input' (T)"), e.getMessage());

            Map<String, String> bad = new LinkedHashMap<>();
            bad.put("b.schema", "B { x: Missing }");
            bad.put("a.schema", "A {\n  x: Missing\n}");
            e = assertThrows(NodoraException.class, () -> engine.compile(typed, bad));
            assertEquals("b.schema:1:8: unknown type \"Missing\"\na.schema:2:6: unknown type \"Missing\"",
                    e.getMessage());

            Map<String, String> nullSource = new HashMap<>();
            nullSource.put("a.schema", null);
            assertThrows(NullPointerException.class, () -> engine.compile(typed, nullSource));
        }
    }

    @Test
    void closedEngineCannotBeUsed() {
        Engine engine = engineWith(args -> "ok");
        Ruleset ruleset = engine.compile("rule R { out r = host::f() }");
        Evaluator evaluator = engine.createEvaluator(ruleset);
        engine.close();
        engine.close();

        assertThrows(IllegalStateException.class, () -> engine.compile("rule R { out r = 1 }"));
        assertThrows(IllegalStateException.class, () -> engine.createEvaluator(ruleset));
        assertThrows(IllegalStateException.class, () -> engine.register(ADD, args -> 1));

        assertEquals("ok", evaluator.evaluate("R", null).output("r", String.class));
        evaluator.close();
    }

    @Test
    void evaluatorsOutliveAbandonedEngines() throws Exception {
        int[] calls = {0};
        Evaluator evaluator = abandonEngine(calls);
        for (int i = 0; i < 10; i++) {
            System.gc();
            Thread.sleep(10);
            new Engine().close();
        }
        assertEquals("ok", evaluator.evaluate("R", null).output("r", String.class));
        assertEquals(1, calls[0]);
        evaluator.close();
    }

    private static Evaluator abandonEngine(int[] calls) {
        Engine engine = engineWith(args -> {
            calls[0]++;
            return "ok";
        });
        return engine.createEvaluator(engine.compile("rule R { out r = host::f() }"));
    }

    @Test
    void abandonedEnginesAreReclaimed() throws Exception {
        int handles = NativeHandle.liveCount();
        int functions = FunctionTable.liveCount();
        List<WeakReference<Object>> captured = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            captured.add(abandonSelfReferencing());
        }
        await("engines", () -> NativeHandle.liveCount() <= handles);
        await("functions", () -> FunctionTable.liveCount() <= functions);
        await("captured objects", () -> captured.stream().allMatch(r -> r.get() == null));
    }

    // The function refers to its engine and evaluator, and nothing is closed.
    private static WeakReference<Object> abandonSelfReferencing() {
        Object payload = new Object();
        Engine engine = new Engine();
        Object[] self = {engine, null, payload};
        engine.register(FunctionSpec.of("host", "f"), args -> self.length);
        Evaluator evaluator = engine.createEvaluator(engine.compile("rule R { out r = host::f() }"));
        self[1] = evaluator;
        assertEquals(3, evaluator.evaluate("R", null).output("r", Integer.class));
        return new WeakReference<>(payload);
    }

    @Test
    void nativeEnginesAreDestroyed() throws Exception {
        Engine closed = new Engine();
        long id = closed.handle.id();
        assertTrue(existsNatively(id));
        closed.close();
        assertTrue(!existsNatively(id));

        long abandoned = new Engine().handle.id();
        await("engine", () -> !existsNatively(abandoned));
    }

    private static boolean existsNatively(long engine) {
        byte[] src = NativeMethods.toCString("rule R { out r = 1 }");
        try {
            Bridge.call(() -> NativeMethods.NodoraEngineCompile(engine, src));
            return true;
        } catch (NodoraException e) {
            assertTrue(e.getMessage().contains("engine not found"), e.getMessage());
            return false;
        }
    }

    @Test
    void functionsAreReleasedWithTheEngine() throws Exception {
        int functions = FunctionTable.liveCount();
        for (int i = 0; i < 20; i++) {
            try (Engine engine = engineWith(args -> 1)) {
                eval(engine, "host::f()");
            }
        }
        await("functions", () -> FunctionTable.liveCount() <= functions);
    }

    @Test
    void callsFunctionsConcurrently() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try (Engine engine = new Engine()) {
            engine.register(ADD, args -> {
                int a = args.get(0, Integer.class);
                int b = args.get(1, Integer.class);
                if (b % 100 == 99) {
                    throw new IllegalArgumentException(a + ":" + b);
                }
                return a + b;
            });
            Ruleset ruleset = engine.compile("rule R { out r = host::add(input.a, input.b) }");
            try (Evaluator evaluator = engine.createEvaluator(ruleset)) {
                List<Future<?>> futures = new ArrayList<>();
                for (int t = 0; t < 16; t++) {
                    int a = t;
                    futures.add(pool.submit(() -> {
                        for (int i = 0; i < 2000; i++) {
                            int b = i;
                            Map<String, Object> input = new HashMap<>();
                            input.put("a", a);
                            input.put("b", b);
                            if (b % 100 == 99) {
                                NodoraException e = assertThrows(NodoraException.class,
                                        () -> evaluator.evaluate("R", input));
                                assertEquals(a + ":" + b, e.getCause().getMessage());
                            } else {
                                assertEquals(a + b, evaluator.evaluate("R", input).output("r", Integer.class));
                            }
                            if (b % 500 == 0) {
                                System.gc();
                                engine.register(FunctionSpec.of("host", "f" + a + "_" + b), args -> null);
                                engine.compile("rule R { out r = host::f" + a + "_" + b + "() }");
                            }
                        }
                    }));
                }
                for (Future<?> future : futures) {
                    future.get();
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
