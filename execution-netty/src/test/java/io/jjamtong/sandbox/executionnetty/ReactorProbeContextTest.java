package io.jjamtong.sandbox.executionnetty;

import static org.junit.jupiter.api.Assertions.*;
import io.jjamtong.sandbox.execution.ProbeContext;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import reactor.core.scheduler.Schedulers;

class ReactorProbeContextTest {
    @Test void reactorCarrierAndExplicitWorkerScopeIsolateReusedThread() {
        var worker = Executors.newSingleThreadExecutor();
        var scheduler = Schedulers.fromExecutorService(worker);
        try {
            for (int i = 1; i <= 12; i++) {
                String parent = String.format("00-%032x-%016x-01", i, i);
                String observed = ExecutionNettyController.contextual(parent, supplied -> {
                    assertNull(ProbeContext.current());
                    try (var scope = ProbeContext.open(supplied)) { return ProbeContext.current(); }
                }, scheduler).block();
                assertEquals(parent, observed);
            }
            assertNull(reactor.core.publisher.Mono.fromCallable(ProbeContext::current).subscribeOn(scheduler).block());
            assertNull(ProbeContext.current());
        } finally {
            scheduler.dispose();
            worker.shutdownNow();
        }
    }

    @Test void failingReactiveTaskRestoresScopeBeforeNextSubscription() {
        var worker = Executors.newSingleThreadExecutor();
        var scheduler = Schedulers.fromExecutorService(worker);
        try {
            assertThrows(IllegalStateException.class, () -> ExecutionNettyController.contextual("synthetic", supplied -> {
                try (var scope = ProbeContext.open(supplied)) { throw new IllegalStateException("synthetic failure"); }
            }, scheduler).block());
            assertNull(reactor.core.publisher.Mono.fromCallable(ProbeContext::current).subscribeOn(scheduler).block());
        } finally {
            scheduler.dispose();
            worker.shutdownNow();
        }
    }
}
