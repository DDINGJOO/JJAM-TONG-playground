package io.jjamtong.sandbox.execution;

import com.zaxxer.hikari.HikariDataSource;
import io.jjamtong.sandbox.common.BuildEvidence;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Manual, bounded synthetic probes. No automatic method instrumentation or span export. */
@Service
public class ProbeService {
    public static final String TOPIC = "execution.probe.v1";
    public static final int WORK_LIMIT = 4;
    private final String mode;
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final StringRedisTemplate redis;
    private final TransactionTemplate transactions;
    private final BuildEvidence evidence;
    private final DataSource dataSource;
    private final Semaphore work = new Semaphore(WORK_LIMIT);
    private final AtomicInteger rejected = new AtomicInteger();

    public record Input(int delayMillis, int retryFailures, boolean dropHeader, boolean failAfterInsert, String eventId) {
        public void validate() {
            if (delayMillis < 0 || delayMillis > 3000 || retryFailures < 0 || retryFailures > 2) {
                throw new IllegalArgumentException("delayMillis must be 0..3000 and retryFailures 0..2");
            }
            if (eventId != null) UUID.fromString(eventId);
        }
    }

    public record Ingress(String name, boolean virtual, String contextBefore) {
        public static Ingress capture() {
            Thread t = Thread.currentThread();
            return new Ingress(t.getName(), t.isVirtual(), ProbeContext.current());
        }
    }

    public ProbeService(@Value("${probe.mode}") String mode, JdbcTemplate jdbc,
            KafkaTemplate<String, String> kafka, StringRedisTemplate redis,
            TransactionTemplate transactions, BuildEvidence evidence, DataSource dataSource) {
        this.mode = mode;
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.redis = redis;
        this.transactions = transactions;
        this.evidence = evidence;
        this.dataSource = dataSource;
    }

    public Map<String, Object> create(Input input, String parent, Ingress ingress) {
        input.validate();
        String normalized = ProbeContext.requestParent(parent);
        if (!work.tryAcquire()) {
            rejected.incrementAndGet();
            throw new Saturated();
        }
        String id = input.eventId() == null ? UUID.randomUUID().toString() : input.eventId();
        String before = ProbeContext.current();
        try {
            observe(id, "request-ingress", normalized, ingress.contextBefore(), null, ingress.name(), ingress.virtual());
            Map<String, Object> result;
            try (var scope = ProbeContext.open(normalized)) {
                observe(id, "request-work", ProbeContext.current(), before, null);
                if (input.delayMillis() > 0) jdbc.queryForList("SELECT pg_sleep(?::double precision / 1000.0)", input.delayMillis());
                String cacheKey = "execution-probe:" + id;
                redis.opsForValue().set(cacheKey, "synthetic", Duration.ofSeconds(60));
                boolean roundTrip = "synthetic".equals(redis.opsForValue().get(cacheKey));
                transactions.executeWithoutResult(status -> {
                    jdbc.update("INSERT INTO execution_probe_outbox(event_id,run_mode,traceparent,drop_header,retry_failures) VALUES (?::uuid,?,?,?,?)",
                            id, mode, ProbeContext.current(), input.dropHeader(), input.retryFailures());
                    if (input.failAfterInsert()) throw new ProbeFailure(id);
                });
                result = new LinkedHashMap<>();
                result.put("eventId", id);
                result.put("traceparent", normalized);
                result.put("mode", mode);
                result.put("ingress", ingress);
                result.put("execution", Ingress.capture());
                result.put("redisRoundTrip", roundTrip);
            }
            return result;
        } finally {
            try {
                observe(id, "request-clean", null, before, ProbeContext.current());
            } finally {
                work.release();
            }
        }
    }

    @Scheduled(fixedDelay = 150)
    public void publishPending() {
        for (Map<String, Object> row : jdbc.queryForList("SELECT event_id::text,traceparent,drop_header,retry_failures FROM execution_probe_outbox WHERE run_mode=? AND NOT published ORDER BY created_at LIMIT 20", mode)) {
            String id = row.get("event_id").toString();
            try {
                publish(id, row.get("traceparent").toString(), (Boolean) row.get("drop_header"), (Integer) row.get("retry_failures"));
                jdbc.update("UPDATE execution_probe_outbox SET published=true,publish_attempts=publish_attempts+1 WHERE event_id=?::uuid AND run_mode=?", id, mode);
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                jdbc.update("UPDATE execution_probe_outbox SET publish_attempts=publish_attempts+1 WHERE event_id=?::uuid AND run_mode=?", id, mode);
                return;
            }
        }
    }

    public Map<String, Object> replay(String id) throws Exception {
        UUID.fromString(id);
        Map<String, Object> row = jdbc.queryForMap("SELECT traceparent,drop_header,retry_failures FROM execution_probe_outbox WHERE event_id=?::uuid AND run_mode=?", id, mode);
        publish(id, row.get("traceparent").toString(), (Boolean) row.get("drop_header"), (Integer) row.get("retry_failures"));
        return Map.of("eventId", id, "replayed", true);
    }

    private void publish(String id, String parent, boolean drop, int failures) throws Exception {
        String before = ProbeContext.current();
        try (var scope = ProbeContext.open(parent)) {
            var record = new ProducerRecord<String, String>(TOPIC, id, id);
            header(record, "probe-mode", mode);
            header(record, "probe-retry-failures", Integer.toString(failures));
            if (!drop) header(record, "traceparent", ProbeContext.current());
            observe(id, "outbox-publish", ProbeContext.current(), before, null);
            kafka.send(record).get(3, TimeUnit.SECONDS);
        } finally {
            observe(id, "publisher-clean", null, before, ProbeContext.current());
        }
    }

    @KafkaListener(topics = TOPIC, groupId = "execution-probe-${probe.mode}")
    public void accept(ConsumerRecord<String, String> record) {
        if (!mode.equals(header(record, "probe-mode"))) return;
        String id = record.value();
        UUID.fromString(id);
        String parent = header(record, "traceparent");
        // Missing transport context deliberately stays missing; no lookup from outbox repairs this negative control.
        if (parent != null) ProbeContext.requestParent(parent);
        int failCount = Integer.parseInt(header(record, "probe-retry-failures"));
        int attempt = jdbc.queryForObject("SELECT COALESCE(MAX(attempt_no),0)+1 FROM execution_probe_attempts WHERE event_id=?::uuid AND run_mode=?", Integer.class, id, mode);
        String before = ProbeContext.current();
        try (var scope = ProbeContext.open(parent)) {
            observe(id, "consumer-attempt", ProbeContext.current(), before, null);
            if (attempt <= failCount) {
                jdbc.update("INSERT INTO execution_probe_attempts VALUES (?::uuid,?,?,?,?)", id, mode, attempt, ProbeContext.current(), "retryable-failure");
                throw new SyntheticDeliveryFailure();
            }
            int applied = jdbc.update("INSERT INTO execution_probe_effects(event_id,run_mode) VALUES (?::uuid,?) ON CONFLICT DO NOTHING", id, mode);
            jdbc.update("INSERT INTO execution_probe_attempts VALUES (?::uuid,?,?,?,?)", id, mode, attempt, ProbeContext.current(), applied == 1 ? "applied" : "duplicate");
        } finally {
            observe(id, "consumer-clean", null, before, ProbeContext.current());
        }
    }

    public Map<String, Object> event(String id) {
        UUID.fromString(id);
        var result = new LinkedHashMap<String, Object>();
        result.put("mode", mode);
        result.put("outbox", jdbc.queryForList("SELECT event_id::text,traceparent,drop_header,retry_failures,published,publish_attempts FROM execution_probe_outbox WHERE event_id=?::uuid AND run_mode=?", id, mode));
        result.put("observations", jdbc.queryForList("SELECT stage,traceparent,context_before,context_after,thread_name,virtual,build_id,artifact_sha256 FROM execution_probe_observations WHERE event_id=?::uuid AND run_mode=? ORDER BY observation_id", id, mode));
        result.put("attempts", jdbc.queryForList("SELECT attempt_no,traceparent,outcome FROM execution_probe_attempts WHERE event_id=?::uuid AND run_mode=? ORDER BY attempt_no", id, mode));
        result.put("effects", jdbc.queryForList("SELECT applied_count FROM execution_probe_effects WHERE event_id=?::uuid AND run_mode=?", id, mode));
        return result;
    }

    public Map<String, Object> runtime(String server) {
        var result = new LinkedHashMap<String, Object>();
        result.put("mode", mode);
        result.put("server", server);
        result.put("javaVersion", System.getProperty("java.version"));
        result.put("manualContextProbe", true);
        result.put("buildEvidence", evidence.view());
        result.put("admissionLimit", WORK_LIMIT);
        result.put("activeWork", WORK_LIMIT - work.availablePermits());
        result.put("rejectedWork", rejected.get());
        if (dataSource instanceof HikariDataSource pool && pool.getHikariPoolMXBean() != null) {
            var state = pool.getHikariPoolMXBean();
            result.put("dbPool", Map.of("limit", pool.getMaximumPoolSize(), "active", state.getActiveConnections(),
                    "idle", state.getIdleConnections(), "waiting", state.getThreadsAwaitingConnection()));
        }
        return result;
    }

    private void observe(String id, String stage, String parent, String before, String after) {
        Thread t = Thread.currentThread();
        observe(id, stage, parent, before, after, t.getName(), t.isVirtual());
    }

    private void observe(String id, String stage, String parent, String before, String after, String name, boolean virtual) {
        jdbc.update("INSERT INTO execution_probe_observations(event_id,run_mode,stage,traceparent,context_before,context_after,thread_name,virtual,build_id,artifact_sha256) VALUES (?::uuid,?,?,?,?,?,?,?,?,?)",
                id, mode, stage, parent, before, after, name, virtual, evidence.build(),
                evidence.identity().map(b -> b.artifactSha256()).orElse("unknown"));
    }

    private static void header(ProducerRecord<String, String> record, String key, String value) {
        record.headers().add(key, value.getBytes(StandardCharsets.US_ASCII));
    }

    private static String header(ConsumerRecord<String, String> record, String key) {
        var value = record.headers().lastHeader(key);
        return value == null ? null : new String(value.value(), StandardCharsets.US_ASCII);
    }

    public static final class Saturated extends RuntimeException { }
    public static final class SyntheticDeliveryFailure extends RuntimeException { }
    public static final class ProbeFailure extends RuntimeException {
        public final String eventId;
        public ProbeFailure(String eventId) { this.eventId = eventId; }
    }
}
