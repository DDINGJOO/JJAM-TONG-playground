package io.jjamtong.sandbox.execution;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@EnableScheduling
public class ProbeConfiguration {
    @Bean BuildEvidence probeBuildEvidence() throws IOException {
        return BuildEvidence.fromEnvironment();
    }

    @Bean DefaultErrorHandler probeErrorHandler() {
        // Test inputs fail at most twice. Exhausted records are explicit failures in the fixture tables.
        // This bounded recoverer is a fixture rule, not a proposed production retry/DLQ policy.
        return new DefaultErrorHandler(new FixedBackOff(100L, 3L));
    }
}
