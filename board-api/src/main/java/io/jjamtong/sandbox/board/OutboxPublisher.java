package io.jjamtong.sandbox.board;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
final class OutboxPublisher {
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    OutboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka) {
        this.jdbc = jdbc;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelayString = "${jjamtong.publish-delay-ms:500}")
    void publishPending() {
        for (Map<String,
            Object> event:jdbc.queryForList("SELECT event_id::text,post_id::text,payload FROM outbox WHERE NOT published ORDER BY created_at,event_id LIMIT 20")) {
            String id = event.get("event_id").toString();
            try {
                kafka.send("board.events", event.get("post_id").toString(), event.get("payload").toString()).get(3, TimeUnit.SECONDS);
                jdbc.update("UPDATE outbox SET published=true,attempts=attempts+1 WHERE event_id=?::uuid", id);
            }
            catch (Exception ex) {
                if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                jdbc.update("UPDATE outbox SET attempts=attempts+1 WHERE event_id=?::uuid", id);
                return;
            }
        }
    }
    void replay(String id) throws Exception {
        String payload = jdbc.queryForObject("SELECT payload FROM outbox WHERE event_id=?::uuid", String.class, id);
        String key = io.jjamtong.sandbox.common.EventCodec.decode(payload).postId();
        kafka.send("board.events", key, payload).get(3, TimeUnit.SECONDS);
    }
}
