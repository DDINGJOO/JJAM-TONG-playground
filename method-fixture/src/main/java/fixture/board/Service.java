package fixture.board;

import fixture.external.ExcludedGateway;
import java.lang.reflect.Method;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class Service {
    private final Repository repository;

    public Service(Repository repository) { this.repository = repository; }

    public String list(String key) {
        validate(key);
        if ("never".equals(key)) return neverExecuted(key);
        return repository.find(key);
    }

    public String lookup(String key, int limit) {
        validate(key);
        return repository.find(key, limit);
    }

    private void validate(String key) {
        RefreshPolicy.validateInput(key);
        if ("denied".equals(key)) throw new Denied();
    }

    private String neverExecuted(String key) { return "NEVER_EXECUTED"; }

    public String reflective(String className, String methodName, String key) throws Exception {
        // className/methodName come from CLI, so static analysis must preserve this unresolved boundary.
        Class<?> type = Class.forName(className);
        Object target = type.getDeclaredConstructor().newInstance();
        Method method = type.getMethod(methodName, String.class);
        return (String) method.invoke(target, key);
    }

    public String async(String key) throws Exception {
        var worker = Executors.newSingleThreadExecutor(task -> new Thread(task, "fixture-async"));
        try {
            var task = new AsyncLookup(repository, key);
            worker.submit(task).get(5, TimeUnit.SECONDS);
            return task.result();
        } finally {
            worker.shutdownNow();
            if (!worker.awaitTermination(5, TimeUnit.SECONDS)) throw new IllegalStateException("Async worker did not terminate");
        }
    }

    public int recursive(int remaining) {
        if (remaining == 0) return 0;
        return 1 + recursive(remaining - 1);
    }

    public String fail(String key) {
        validate(key);
        throw new IllegalStateException("synthetic-fixture-error");
    }

    public String excluded(String key) {
        String result = ExcludedGateway.lookup(key);
        try {
            nativeProbe();
            throw new IllegalStateException("Native test method unexpectedly linked");
        } catch (UnsatisfiedLinkError expected) {
            return result;
        }
    }

    private static native int nativeProbe();

    public static final class Denied extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
