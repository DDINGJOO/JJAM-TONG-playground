package io.jjamtong.sandbox.execution;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import io.jjamtong.sandbox.common.BuildEvidence;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ProbeConsumerTest {
    @Test void retriesKeepEventIdentityButCleanContextAndMissingHeadersStayMissing() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        String id = UUID.randomUUID().toString();
        String parent = "00-11111111111111111111111111111111-1111111111111111-01";
        AtomicInteger attempts = new AtomicInteger();
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(id), eq("test")))
                .thenAnswer(call -> attempts.incrementAndGet());
        when(jdbc.update(startsWith("INSERT INTO execution_probe_effects"), eq(id), eq("test"))).thenReturn(1);
        var evidence = new BuildEvidence(Path.of(".local/nonexistent-fixture-sidecar"), Path.of("unused"));
        var service = new ProbeService("test", jdbc, null, null, null, evidence, null);
        var record = record(id, parent, "2");
        assertThrows(ProbeService.SyntheticDeliveryFailure.class, () -> service.accept(record));
        assertNull(ProbeContext.current());
        assertThrows(ProbeService.SyntheticDeliveryFailure.class, () -> service.accept(record));
        assertNull(ProbeContext.current());
        service.accept(record);
        assertNull(ProbeContext.current());
        verify(jdbc).update(eq("INSERT INTO execution_probe_attempts VALUES (?::uuid,?,?,?,?)"), eq(id), eq("test"), eq(1), eq(parent), eq("retryable-failure"));
        verify(jdbc).update(eq("INSERT INTO execution_probe_attempts VALUES (?::uuid,?,?,?,?)"), eq(id), eq("test"), eq(3), eq(parent), eq("applied"));
        service.accept(record(id, null, "0"));
        assertNull(ProbeContext.current());
        verify(jdbc).update(eq("INSERT INTO execution_probe_attempts VALUES (?::uuid,?,?,?,?)"), eq(id), eq("test"), eq(4), isNull(), eq("applied"));
    }

    private static ConsumerRecord<String, String> record(String id, String parent, String failures) {
        var result = new ConsumerRecord<String, String>(ProbeService.TOPIC, 0, 0, id, id);
        result.headers().add("probe-mode", "test".getBytes(StandardCharsets.US_ASCII));
        result.headers().add("probe-retry-failures", failures.getBytes(StandardCharsets.US_ASCII));
        if (parent != null) result.headers().add("traceparent", parent.getBytes(StandardCharsets.US_ASCII));
        return result;
    }
}
