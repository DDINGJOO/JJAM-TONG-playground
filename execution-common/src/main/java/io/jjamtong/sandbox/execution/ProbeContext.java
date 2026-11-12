package io.jjamtong.sandbox.execution;

import java.util.UUID;
import java.util.regex.Pattern;

/** Explicit context used only by the synthetic fixture, not automatic instrumentation. */
public final class ProbeContext {
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
    // Carry the whole flags byte opaquely; sampled and other SDK/spec flags may coexist.
    private static final Pattern CONTROLLED_PARENT = Pattern.compile("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");

    private ProbeContext() { }

    public static String current() { return CURRENT.get(); }

    public static String requestParent(String supplied) {
        if (supplied == null) {
            String trace = UUID.randomUUID().toString().replace("-", "");
            String span = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            return "00-" + trace + "-" + span + "-01";
        }
        if (!CONTROLLED_PARENT.matcher(supplied).matches()
                || supplied.substring(3, 35).equals("0".repeat(32))
                || supplied.substring(36, 52).equals("0".repeat(16))) {
            throw new IllegalArgumentException("Fixture accepts a nonzero version-00 traceparent only");
        }
        return supplied;
    }

    public static Scope open(String value) { return new Scope(value); }

    public static final class Scope implements AutoCloseable {
        private final Thread owner = Thread.currentThread();
        private final String previous = CURRENT.get();
        private boolean closed;

        private Scope(String value) {
            set(value);
        }

        @Override public void close() {
            if (Thread.currentThread() != owner) throw new IllegalStateException("Context scope closed on another thread");
            if (!closed) {
                set(previous);
                closed = true;
            }
        }
    }

    private static void set(String value) {
        if (value == null) CURRENT.remove(); else CURRENT.set(value);
    }
}
