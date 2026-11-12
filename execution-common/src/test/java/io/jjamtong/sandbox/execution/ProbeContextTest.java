package io.jjamtong.sandbox.execution;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class ProbeContextTest {
    private static final String FIRST = "00-11111111111111111111111111111111-1111111111111111-01";
    private static final String SECOND = "00-22222222222222222222222222222222-2222222222222222-01";

    @Test void nestedScopesRestoreAndRemove() {
        assertNull(ProbeContext.current());
        try (var outer = ProbeContext.open(FIRST)) {
            assertEquals(FIRST, ProbeContext.current());
            try (var inner = ProbeContext.open(SECOND)) { assertEquals(SECOND, ProbeContext.current()); }
            assertEquals(FIRST, ProbeContext.current());
            try (var missing = ProbeContext.open(null)) { assertNull(ProbeContext.current()); }
            assertEquals(FIRST, ProbeContext.current());
        }
        assertNull(ProbeContext.current());
    }

    @Test void exceptionsDoNotLeakOntoReusedWorker() throws Exception {
        try (var worker = Executors.newSingleThreadExecutor()) {
            assertThrows(Exception.class, () -> worker.submit(() -> {
                try (var scope = ProbeContext.open(FIRST)) { throw new IllegalStateException("synthetic"); }
            }).get());
            assertNull(worker.submit(ProbeContext::current).get());
            assertEquals(SECOND, worker.submit(() -> {
                try (var scope = ProbeContext.open(SECOND)) { return ProbeContext.current(); }
            }).get());
            assertNull(worker.submit(ProbeContext::current).get());
        }
    }

    @Test void threadLocalDoesNotPretendToPropagateToVirtualThreads() throws Exception {
        try (var scope = ProbeContext.open(FIRST); var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            assertNull(workers.submit(ProbeContext::current).get());
            assertEquals(FIRST, workers.submit(() -> {
                try (var captured = ProbeContext.open(FIRST)) { return ProbeContext.current(); }
            }).get());
            assertEquals(FIRST, ProbeContext.current());
        }
        assertNull(ProbeContext.current());
    }

    @Test void controlledParentRetainsInputAndRejectsInvalidIds() {
        assertEquals(FIRST, ProbeContext.requestParent(FIRST));
        assertTrue(ProbeContext.requestParent(null).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01"));
        assertThrows(IllegalArgumentException.class, () -> ProbeContext.requestParent("missing"));
        assertThrows(IllegalArgumentException.class, () -> ProbeContext.requestParent("00-" + "0".repeat(32) + "-1111111111111111-01"));
    }

    @Test void sdkRandomFlagAndUnknownBitsRemainOpaqueCarrierData() {
        for (String flags : new String[] {"00", "01", "03", "a0", "ff"}) {
            String parent = FIRST.substring(0, 53) + flags;
            assertEquals(parent, ProbeContext.requestParent(parent));
            try (var scope = ProbeContext.open(parent)) { assertEquals(parent, ProbeContext.current()); }
            assertNull(ProbeContext.current());
        }
    }

    @Test void malformedFlagsAndZeroSpanIdStillFailClosed() {
        for (String flags : new String[] {"0", "001", "0g", "FF", "+1"}) {
            assertThrows(IllegalArgumentException.class, () -> ProbeContext.requestParent(FIRST.substring(0, 53) + flags));
        }
        assertThrows(IllegalArgumentException.class, () -> ProbeContext.requestParent("00-" + "1".repeat(32) + "-" + "0".repeat(16) + "-03"));
    }
}
