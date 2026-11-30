// Run with: `make example`

import java.util.HashMap;
import java.util.Map;
import org.nodora.EvaluationResult;
import org.nodora.Evaluator;
import org.nodora.Nodora;
import org.nodora.Ruleset;
import org.nodora.SignalDispatcher;

public class Basic {
    public static void main(String[] args) {
        Ruleset ruleset = Nodora.compile(
                "signal Greet(name)\n"
                + "rule AdultCheck {\n"
                + "    out is_adult = input.age >= 18\n"
                + "    emit Greet(input.name)\n"
                + "}\n");

        Map<String, Object> input = new HashMap<>();
        input.put("age", 21);
        input.put("name", "Alice");

        try (Evaluator evaluator = ruleset.createEvaluator()) {
            EvaluationResult result = evaluator.evaluate("AdultCheck", input);

            System.out.println("is_adult = " + result.output("is_adult", Boolean.class));

            // Subscribe listeners to specific signals instead of switching over each one
            SignalDispatcher signals = new SignalDispatcher();
            signals.on("Greet", s -> System.out.println("Greetings, " + s.arg(0, String.class) + "!"));
            signals.dispatch(result);
        }
    }
}
