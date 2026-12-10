# nodora-java

Java bindings for the [Nodora](https://nodora.org) rule engine.

### Install

Maven:

```xml
<dependency>
  <groupId>org.nodora</groupId>
  <artifactId>nodora</artifactId>
  <version>0.6.1</version>
</dependency>
```

Gradle:

```kotlin
implementation("org.nodora:nodora:0.6.1")
```

Requires Java 8+.

### Prebuilt runtimes

The native engine ships inside the jar and is loaded automatically through
[JNA](https://github.com/java-native-access/jna). Prebuilt for:

- `linux-x86-64`
- `linux-aarch64`
- `darwin-x86-64`
- `darwin-aarch64`
- `win32-x86-64`

Other platforms build from source (needs Go 1.24+ with cgo), see
[Development](#development). To load an engine from elsewhere, point
`-Djna.library.path` at the directory containing it.

On Java 24+, pass `--enable-native-access=ALL-UNNAMED` to silence the JVM's
native access warning.

## Usage

```java
import java.util.Map;
import org.nodora.*;

Engine engine = new Engine();

Ruleset ruleset = engine.compile("""
    rule AdultCheck {
        out is_adult = input.age >= 18
    }
    """);

try (Evaluator evaluator = engine.createEvaluator(ruleset)) {
    EvaluationResult result = evaluator.evaluate("AdultCheck", Map.of("age", 21));

    System.out.println(result.output("is_adult", Boolean.class)); // true
}
```

`evaluate` takes any object (a map, a bean, a record, ...); it is serialized to
JSON with Jackson and becomes the rule's `input`.

Outputs can be read one at a time, bound to a class of your own, or accessed as
Jackson `JsonNode` values:

```java
boolean adult = result.output("is_adult", Boolean.class);
List<String> tags = result.output("tags", new TypeReference<List<String>>() {});
Decision decision = result.outputsAs(Decision.class);
JsonNode raw = result.getOutputs().get("is_adult");
```

Signals emitted by a rule are returned in the result. You can read the raw list
directly:

```java
for (EmittedSignal signal : result.getEmittedSignals()) {
    System.out.println(signal); // Greet("Alice")
}
```

Or subscribe listeners to specific signals with a `SignalDispatcher`, so you
don't have to switch over each signal by name:

```java
SignalDispatcher signals = new SignalDispatcher();
signals.on("Greet", s -> System.out.println("Greetings, " + s.arg(0, String.class) + "!"));
signals.onAny(s -> logger.debug("signal {}", s.getName())); // catch-all

EvaluationResult result = evaluator.evaluate("AdultCheck", Map.of("age", 21, "name", "Alice"));
signals.dispatch(result);
```

`on` and `onAny` return a `Subscription` you can close to unsubscribe.
`arg(index, type)` deserializes a positional argument to the type you expect.

Dispatch is synchronous: the decision (rule outputs) is already returned before
you dispatch, so keep handlers fast. For a slow or best-effort effect such as
sending an email, have the handler hand the work off to a queue or outbox and
return, rather than blocking in the handler.

A precompiled ruleset (e.g. the output of `nodora compile`) can be loaded
without recompiling the source:

```java
Ruleset ruleset = Ruleset.fromJson(rulesetJson);
```

Engines and evaluators own native handles, so close them when you are done
(try-with-resources is the easiest way). Most applications need a single engine.
Both can be reused and shared between threads, and evaluators keep working after
their engine is closed.

### Input schemas

A rule can declare the shape of its input with a schema (`rule R for T`). Pass
the schema sources to `compile`, keyed by a name that appears in error messages:

```java
Ruleset ruleset = engine.compile("""
    rule AdultCheck for Applicant {
        out is_adult = input.age >= 18
    }
    """, Map.of("app.schema", "Applicant { age: number, name: string }"));
```

A rule that reads a field the schema does not declare fails to compile, and
`evaluate` throws a `NodoraException` when a required field is missing or has
the wrong type. Extra fields in the input are allowed.

### Custom functions

Rules can call functions implemented in Java:

```java
engine.register(
    FunctionSpec.of("risk", "score")
        .arg("amount", Type.NUMBER)
        .optionalArg("country", Type.STRING)
        .returns(Type.NUMBER),
    args -> {
        double amount = args.get(0, Double.class);
        return args.has(1) ? amount / 50 : amount / 100;
    });

Ruleset ruleset = engine.compile("""
    rule Review {
        out flagged = risk::score(input.amount, input.country) > 10
    }
    """);
```

Arguments are read as Java types, and the result is serialized to JSON with
Jackson. Return `HostFunction.UNDEFINED` for a result that is undefined rather
than `null`. If the function throws, the evaluation fails with a
`NodoraException` that has the exception as its cause.

Arguments and results cross the native boundary as JSON on every call, so the
cost grows with their size. Pass only the fields the function needs rather than
large objects or arrays.

Functions are called on the thread that evaluates the rule, possibly on several
threads at once, so keep them fast and thread-safe. They are never called while
compiling.

Functions belong to the engine they are registered in, and are provided by the
engine a ruleset is evaluated with. To test a ruleset, evaluate it with an engine
that has fakes:

```java
Engine fakes = new Engine().register(spec, args -> 42);
Evaluator evaluator = fakes.createEvaluator(ruleset);
```

## API

| Member                                             | Purpose                                    |
| -------------------------------------------------- | ------------------------------------------ |
| `Engine.compile(source)`                           | Compile Nodora source to a ruleset.        |
| `Engine.compile(source, schemas)`                  | Compile with input schemas.                |
| `Engine.createEvaluator(ruleset)`                  | Build a reusable evaluator.                |
| `Engine.register(spec, function)`                  | Register a custom function.                |
| `FunctionSpec`, `Type`                             | Describe a custom function.                |
| `HostFunction`, `Arguments`                        | Implement a custom function.               |
| `Ruleset.fromJson(json)`                           | Load a precompiled ruleset.                |
| `Ruleset.toJson()` / `toJsonNode()`                | Serialize the ruleset back to JSON.        |
| `Evaluator.evaluate(rule, input)`                  | Run a rule against any serializable input. |
| `Evaluator.evaluateJson(rule, json)`               | Run a rule against a raw JSON input.       |
| `EvaluationResult.output(name, type)`              | Read one output as a Java type.            |
| `EvaluationResult.outputsAs(type)`                 | Bind all outputs to an object.             |
| `EvaluationResult.getOutputs()`                    | Named outputs as `JsonNode` values.        |
| `EvaluationResult.getEmittedSignals()`             | Emitted signals, in order.                 |
| `EmittedSignal.arg(index, type)`                   | Read a signal argument as a Java type.     |
| `SignalDispatcher`                                 | Route emitted signals to named listeners.  |
| `NodoraException`                                  | Thrown on compile/evaluation errors.       |

## Development

The library builds without the native engine (JDK 9+), but running tests or the
example requires it. Building the engine needs a Go 1.24+ toolchain with cgo (a
working C compiler):

```sh
make native    # build the native engine into runtimes/<os>-<arch>
make test      # build the engine, then run the test suite
make example   # run the example
make package   # -> target/nodora-<version>.jar
```

On Windows, run `build/build-native.ps1` and `mvnw.cmd` directly. The script
requires a MinGW-w64 `gcc` on `PATH` for cgo.

CI (`.github/workflows/build.yml`) builds the native engine for every supported
platform, packs them all into a single cross-platform jar, and on tag pushes
publishes it to Maven Central. Publishing needs the repository secrets
`CENTRAL_USERNAME`, `CENTRAL_PASSWORD`, `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE`.

## License

Apache-2.0.
