package io.jjamtong.sandbox.board;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
final class LocalFaults {
    private final boolean enabled;
    private volatile int delayMillis;
    private final AtomicBoolean failNextWrite = new AtomicBoolean();
    LocalFaults(@Value("${jjamtong.test-faults:false}") boolean enabled) {
        this.enabled = enabled;
    }
    void configure(int delayMillis, boolean failNext) {
        if (!enabled) {
            throw new UnsupportedOperationException("Local faults disabled");
        }
        if (delayMillis<0  ||  delayMillis>2000) {
            throw new IllegalArgumentException("delayMillis must be 0..2000");
        }
        this.delayMillis = delayMillis;
        failNextWrite.set(failNext);
    }
    void beforeRead(JdbcTemplate jdbc) {
        if (delayMillis>0) jdbc.execute("SELECT pg_sleep("+(delayMillis/1000.0)+")");
    }
    void afterPostWrite(JdbcTemplate jdbc) {
        if (failNextWrite.compareAndSet(true, false)) jdbc.execute("SELECT 1 / 0");
    }
    boolean enabled() {
        return enabled;
    }
}
