package io.jjamtong.sandbox.activity;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
final class ActivityController {
    private final JdbcTemplate jdbc;
    private final BuildEvidence evidence;
    ActivityController(JdbcTemplate jdbc, BuildEvidence evidence) {
        this.jdbc = jdbc;
        this.evidence = evidence;
    }

    @GetMapping("/activities/{postId}")
    Object activities(@PathVariable String postId) {
        return jdbc.queryForList("SELECT event_id::text,post_id::text,action,title,origin_build FROM activities WHERE post_id=?::uuid ORDER BY occurred_at,event_id",
            postId);
    }

    @GetMapping("/evidence/build")
    Map<String, Object> build() {
        return evidence.view();
    }
}
