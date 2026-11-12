package io.jjamtong.sandbox.executionnetty;

import io.jjamtong.sandbox.execution.ProbeContext;
import io.jjamtong.sandbox.execution.ProbeService;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

@RestController
class ExecutionNettyController {
    private static final String CONTEXT_KEY = "execution-probe-parent";
    private final ProbeService probes;
    private final Scheduler scheduler;
    private final ThreadPoolExecutor executor;

    ExecutionNettyController(ProbeService probes, Scheduler scheduler, ThreadPoolExecutor executor) {
        this.probes = probes;
        this.scheduler = scheduler;
        this.executor = executor;
    }

    @PostMapping("/probe/requests")
    Mono<ResponseEntity<Map<String, Object>>> create(
            @RequestHeader(value = "traceparent", required = false) String parent,
            @RequestBody ProbeService.Input input) {
        input.validate();
        String normalized = ProbeContext.requestParent(parent);
        var ingress = ProbeService.Ingress.capture();
        return contextual(normalized, value -> probes.create(input, value, ingress), scheduler)
                .map(body -> ResponseEntity.status(201).body(body));
    }

    /** Read the carrier from Reactor Context after subscription; Scope belongs to blocking work, not the event loop. */
    static <T> Mono<T> contextual(String parent, ContextWork<T> work, Scheduler scheduler) {
        return Mono.deferContextual(context -> Mono.fromCallable(() -> work.call(context.get(CONTEXT_KEY)))
                .subscribeOn(scheduler)).contextWrite(context -> context.put(CONTEXT_KEY, parent));
    }

    @FunctionalInterface interface ContextWork<T> { T call(String parent) throws Exception; }

    @GetMapping("/probe/events/{id}")
    Mono<?> event(@PathVariable String id) { return blocking(() -> probes.event(id)); }

    @PostMapping("/probe/replay/{id}")
    Mono<?> replay(@PathVariable String id) { return blocking(() -> probes.replay(id)); }

    @GetMapping("/probe/runtime")
    Object runtime() {
        Map<String, Object> result = probes.runtime("Netty");
        result.put("executor", Map.of("limit", 4, "queueLimit", 4,
                "active", executor.getActiveCount(), "queued", executor.getQueue().size()));
        return result;
    }

    @GetMapping("/probe/health")
    Object health() { return Map.of("ready", true, "thread", ProbeService.Ingress.capture()); }

    private <T> Mono<T> blocking(Callable<T> task) { return Mono.fromCallable(task).subscribeOn(scheduler); }

    @ExceptionHandler({ProbeService.Saturated.class, RejectedExecutionException.class})
    ResponseEntity<?> saturated() { return ResponseEntity.status(429).body(Map.of("error", "work-or-queue-limit")); }

    @ExceptionHandler(ProbeService.ProbeFailure.class)
    ResponseEntity<?> injected(ProbeService.ProbeFailure failure) {
        return ResponseEntity.status(503).body(Map.of("error", "injected-rollback", "eventId", failure.eventId));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid() { return ResponseEntity.badRequest().body(Map.of("error", "invalid-probe-input")); }
}
