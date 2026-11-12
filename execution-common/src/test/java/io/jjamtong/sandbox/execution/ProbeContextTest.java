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
}
