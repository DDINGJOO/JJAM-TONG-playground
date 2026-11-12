package io.jjamtong.sandbox.activity;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/** Bounded local verification state; does not contain event bodies or identifiers. */
@Component
final class ConsumerRetryState {
    private final AtomicInteger maxDeliveryAttempt = new AtomicInteger();

    void failedDelivery(int attempt) {
        maxDeliveryAttempt.accumulateAndGet(attempt, Math::max);
    }

    int maxDeliveryAttempt() {
        return maxDeliveryAttempt.get();
    }

    void reset() {
        maxDeliveryAttempt.set(0);
    }
}
