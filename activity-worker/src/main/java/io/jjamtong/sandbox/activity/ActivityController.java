package io.jjamtong.sandbox.activity;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
final class ActivityController {
    private final JdbcTemplate jdbc;
    private final BuildEvidence evidence;
    private final ConsumerRetryState retries;
    private final boolean testFaults;

    ActivityController(JdbcTemplate jdbc, BuildEvidence evidence, ConsumerRetryState retries,
            @Value("${jjamtong.test-faults:false}") boolean testFaults) {
        this.jdbc = jdbc;
        this.evidence = evidence;
        this.retries = retries;
        this.testFaults = testFaults;
    }

    @GetMapping("/activities/{postId}")
    Object activities(@PathVariable String postId) {
        return jdbc.queryForList("SELECT event_id::text,post_id::text,action,title,origin_build FROM activities WHERE post_id=?::uuid ORDER BY occurred_at,event_id", postId);
    }

    @GetMapping("/evidence/build")
    Map<String, Object> build() {
        return evidence.view();
    }

    @GetMapping("/_test/consumer")
    Map<String, Integer> retryState() {
        requireLocalTests();
        return Map.of("maxDeliveryAttempt", retries.maxDeliveryAttempt());
    }

    @PostMapping("/_test/consumer/reset")
    Map<String, Integer> resetRetries() {
        requireLocalTests();
        retries.reset();
        return Map.of("maxDeliveryAttempt", 0);
    }

    private void requireLocalTests() {
        if (!testFaults) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
