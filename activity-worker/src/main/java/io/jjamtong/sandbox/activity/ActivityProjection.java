package io.jjamtong.sandbox.activity;

import io.jjamtong.sandbox.common.EventCodec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class ActivityProjection {
    private final JdbcTemplate jdbc;
    ActivityProjection(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @KafkaListener(topics = "board.events", groupId = "activity-projection-v1")
    @Transactional
    public void accept(String json) {
        var event = EventCodec.decode(json);
        int inserted = jdbc.update("INSERT INTO processed_events(event_id) VALUES (?::uuid) ON CONFLICT DO NOTHING", event.eventId());
        if (inserted == 0) {
            return;
        }
        jdbc.update("INSERT INTO activities(event_id,post_id,action,title,origin_build,occurred_at) VALUES (?::uuid,?::uuid,?,?,?,?::timestamptz)",
            event.eventId(),
            event.postId(),
            event.action(),
            event.title(),
            event.originBuild(),
            event.occurredAt());
    }
}
