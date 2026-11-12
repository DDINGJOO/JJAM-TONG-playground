package io.jjamtong.sandbox.board;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
class BoardController {
    record WriteRequest(String title, String content) {
    }
    record FaultRequest(int delayMillis, boolean failNextWrite) {
    }

    private final PostWriteService writes;
    private final PostReadService reads;
    private final LocalFaults faults;
    private final OutboxPublisher publisher;
    private final JdbcTemplate jdbc;
    private final BuildEvidence evidence;
    BoardController(PostWriteService writes,
        PostReadService reads,
        LocalFaults faults,
        OutboxPublisher publisher,
        JdbcTemplate jdbc,
        BuildEvidence evidence) {
        this.writes = writes;
        this.reads = reads;
        this.faults = faults;
        this.publisher = publisher;
        this.jdbc = jdbc;
        this.evidence = evidence;
    }

    @PostMapping("/posts")
    ResponseEntity<Post> create(@RequestBody WriteRequest r) {
        return ResponseEntity.status(201).body(writes.create(r.title(), r.content()));
    }

    @GetMapping("/posts/{id}")
    ResponseEntity<Post> find(@PathVariable String id, @RequestParam(defaultValue = "false") boolean fresh) {
        var read = reads.find(id, fresh);
        return ResponseEntity.ok().header("X-Cache", read.source()).body(read.post());
    }

    @PutMapping("/posts/{id}")
    Post update(@PathVariable String id, @RequestBody WriteRequest r) {
        Post p = writes.update(id, r.title(), r.content());
        reads.invalidate(id);
        return p;
    }

    @DeleteMapping("/posts/{id}")
    ResponseEntity<Void> delete(@PathVariable String id) {
        writes.delete(id);
        reads.invalidate(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/evidence/build")
    Map<String, Object> build() {
        return evidence.view();
    }

    @PostMapping("/_test/faults")
    Map<String, Object> configure(@RequestBody FaultRequest r) {
        faults.configure(r.delayMillis(), r.failNextWrite());
        return Map.of("delayMillis", r.delayMillis(),"failNextWrite", r.failNextWrite());
    }

    @GetMapping("/_test/stats")
    Map<String, Object> stats() {
        requireFaults();
        return Map.of("posts",
            jdbc.queryForObject("SELECT count(*) FROM posts", Long.class),
            "outbox",
            jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class),
            "pending",
            jdbc.queryForObject("SELECT count(*) FROM outbox WHERE NOT published", Long.class));
    }

    @GetMapping("/_test/outbox/{postId}")
    Object outbox(@PathVariable String postId) {
        requireFaults();
        return jdbc.queryForList("SELECT event_id::text,published,attempts FROM outbox WHERE post_id=?::uuid ORDER BY created_at", postId);
    }

    @PostMapping("/_test/replay/{eventId}")
    Map<String, String> replay(@PathVariable String eventId) throws Exception {
        requireFaults();
        publisher.replay(eventId);
        return Map.of("replayed", eventId);
    }

    private void requireFaults() {
        if (!faults.enabled()) {
            throw new UnsupportedOperationException("Local test endpoints disabled");
        }
    }

    @ExceptionHandler(PostWriteService.PostMissing.class)
    ResponseEntity<?> missing() {
        return ResponseEntity.status(404).body(Map.of("error","post-not-found"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Map.of("error","invalid-request"));
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    ResponseEntity<?> forbidden() {
        return ResponseEntity.status(404).body(Map.of("error","local-test-disabled"));
    }
}
