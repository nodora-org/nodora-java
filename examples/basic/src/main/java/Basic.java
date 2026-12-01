// Run with: `make example`

import java.util.HashMap;
import java.util.Map;
import org.nodora.Engine;
import org.nodora.EvaluationResult;
import org.nodora.Evaluator;
import org.nodora.FunctionSpec;
import org.nodora.Ruleset;
import org.nodora.SignalDispatcher;
import org.nodora.Type;

public class Basic {
    public static void main(String[] args) {
        try (Engine engine = new Engine()) {
            // Rules can call functions implemented in Java
            engine.register(
                    FunctionSpec.of("users", "title").arg("name", Type.STRING).returns(Type.STRING),
                    a -> a.get(0, String.class).equals("Alice") ? "Dr. Alice" : a.get(0));

            Ruleset ruleset = engine.compile(
                    "signal Greet(name)\n"
                    + "rule AdultCheck {\n"
                    + "    out is_adult = input.age >= 18\n"
                    + "    emit Greet(users::title(input.name))\n"
                    + "}\n");

            Map<String, Object> input = new HashMap<>();
            input.put("age", 21);
            input.put("name", "Alice");

            try (Evaluator evaluator = engine.createEvaluator(ruleset)) {
                EvaluationResult result = evaluator.evaluate("AdultCheck", input);

                System.out.println("is_adult = " + result.output("is_adult", Boolean.class));

                // Subscribe listeners to specific signals instead of switching over each one
                SignalDispatcher signals = new SignalDispatcher();
                signals.on("Greet", s -> System.out.println("Greetings, " + s.arg(0, String.class) + "!"));
                signals.dispatch(result);
            }
        }
    }
}
