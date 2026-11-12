package fixture.board;

import java.nio.charset.StandardCharsets;
import java.util.Set;

public final class Main {
    private Main() { }

    public static void main(String[] args) throws Exception {
        String scenario = "normal";
        String reflectionClass = "fixture.board.JdbcRepository";
        String reflectionMethod = "find";
        int iterations = 1;
        int warmup = 0;
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 == args.length) throw new IllegalArgumentException("Each option needs a value");
            switch (args[i]) {
                case "--scenario" -> scenario = args[i + 1];
                case "--iterations" -> iterations = Integer.parseInt(args[i + 1]);
                case "--warmup" -> warmup = Integer.parseInt(args[i + 1]);
                case "--reflection-class" -> reflectionClass = args[i + 1];
                case "--reflection-method" -> reflectionMethod = args[i + 1];
                default -> throw new IllegalArgumentException("Unknown option");
            }
        }
        if (!Set.of("normal", "denied", "overload", "jdbc", "cache", "reflection", "async", "recursive", "error", "excluded").contains(scenario)
                || iterations < 1 || iterations > 10000 || warmup < 0 || warmup > 1000) {
            throw new IllegalArgumentException("Invalid bounded fixture input");
        }
        String variant;
        try (var in = Main.class.getResourceAsStream("/fixture-variant.txt")) {
            if (in == null) throw new IllegalStateException("Build variant resource missing");
            variant = new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim();
        }
        var controller = new Controller(reflectionClass, reflectionMethod);
        for (int iteration = 1 - warmup; iteration <= iterations; iteration++) {
            String status = "ok";
            String result;
            long started = iteration > 0 ? System.nanoTime() : 0;
            try {
                result = controller.scenario(scenario);
            } catch (Service.Denied denied) {
                status = "denied";
                result = "ACCESS_DENIED";
            } catch (IllegalStateException failure) {
                if (!"error".equals(scenario)) throw failure;
                status = "error";
                result = "EXPECTED_FAILURE";
            }
            if (iteration <= 0) continue;
            long elapsedNanos = System.nanoTime() - started;
            // These are business-output codes only. Instrumentation must not capture arguments/return values.
            System.out.println("{\"kind\":\"BUSINESS_OUTCOME\",\"scenario\":\"" + scenario
                    + "\",\"iteration\":" + iteration + ",\"status\":\"" + status
                    + "\",\"result\":\"" + result + "\",\"variant\":\"" + variant
                    + "\",\"elapsedNanos\":" + elapsedNanos + "}");
        }
    }
}
