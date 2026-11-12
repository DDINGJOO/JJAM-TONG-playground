package io.jjamtong.sandbox.activity;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class ConsumerFailureConfiguration {
    @Bean
    DefaultErrorHandler consumerErrorHandler(ConsumerRetryState state) {
        var handler = new DefaultErrorHandler((record, exception) -> {
            // No silent recoverer is allowed to advance past a failed event.
            throw new IllegalStateException("Automatic record recovery is disabled", exception);
        }, new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        // Override the framework's fatal classifications too: poison records block progress.
        handler.setClassifications(Map.of(), true);
        handler.setAckAfterHandle(false);
        handler.setCommitRecovered(false);
        handler.setRetryListeners((record, exception, attempt) -> state.failedDelivery(attempt));
        return handler;
    }
}
