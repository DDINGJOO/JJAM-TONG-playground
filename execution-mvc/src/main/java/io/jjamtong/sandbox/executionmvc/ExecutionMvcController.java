package io.jjamtong.sandbox.executionmvc;

import io.jjamtong.sandbox.execution.ProbeService;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
class ExecutionMvcController {
    private final ProbeService probes;

    ExecutionMvcController(ProbeService probes) { this.probes = probes; }

    @PostMapping("/probe/requests")
    ResponseEntity<?> create(@RequestHeader(value = "traceparent", required = false) String parent,
            @RequestBody ProbeService.Input input) {
        return ResponseEntity.status(201).body(probes.create(input, parent, ProbeService.Ingress.capture()));
    }

    @GetMapping("/probe/events/{id}")
    Object event(@PathVariable String id) { return probes.event(id); }

    @PostMapping("/probe/replay/{id}")
    Object replay(@PathVariable String id) throws Exception { return probes.replay(id); }

    @GetMapping("/probe/runtime")
    Object runtime() { return probes.runtime("Tomcat"); }

    @GetMapping("/probe/health")
    Object health() { return Map.of("ready", true, "thread", ProbeService.Ingress.capture()); }

    @ExceptionHandler(ProbeService.Saturated.class)
    ResponseEntity<?> saturated() { return ResponseEntity.status(429).body(Map.of("error", "work-limit")); }

    @ExceptionHandler(ProbeService.ProbeFailure.class)
    ResponseEntity<?> injected(ProbeService.ProbeFailure failure) {
        return ResponseEntity.status(503).body(Map.of("error", "injected-rollback", "eventId", failure.eventId));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid() { return ResponseEntity.badRequest().body(Map.of("error", "invalid-probe-input")); }
}
