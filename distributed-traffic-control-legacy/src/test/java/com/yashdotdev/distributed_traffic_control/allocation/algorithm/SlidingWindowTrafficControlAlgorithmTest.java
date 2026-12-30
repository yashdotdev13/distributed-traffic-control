package com.yashdotdev.distributed_traffic_control.allocation.algorithm;


import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.Quota;
import com.yashdotdev.distributed_traffic_control.quota.QuotaConsumptionResult;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.SlidingWindowTrafficControlAlgorithm;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class SlidingWindowTrafficControlAlgorithmTest {

    private static final Instant START_TIME = Instant.parse("2026-09-02T10:00:00Z");

    @Test
    void shouldAllowRequestWhenCapacityIsAvailable() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = createPolicy(5, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, 5, START_TIME);
        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);

        assertTrue(result.isConsumed());
        assertEquals(4, result.getRemainingCapacity());
    }

    @Test
    void shouldRejectRequestWhenWindowCapacityIsExhausted() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = createPolicy(3, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, 3, START_TIME);
        algorithm.tryConsume(quota, policy);
        algorithm.tryConsume(quota, policy);
        algorithm.tryConsume(quota, policy);
        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);
        assertFalse(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldAllowRequestWhenOldRequestLeavesSlidingWindow() {
        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = createPolicy(3, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, 3, START_TIME);
        algorithm.tryConsume(quota, policy);
        clock.advanceSeconds(10);
        algorithm.tryConsume(quota, policy);

        clock.advanceSeconds(10);
        algorithm.tryConsume(quota, policy);

        assertFalse(algorithm.tryConsume(quota, policy).isConsumed());

        /*
         * The first request happened at 10:00:00.
         * At 10:01:01 it is outside the 60-second
         * sliding window.
         */
        clock.advanceSeconds(41);
        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);
        assertTrue(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldNotRemoveRequestBeforeWindowExpires() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = createPolicy(2, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, 2, START_TIME);
        algorithm.tryConsume(quota, policy);
        clock.advanceSeconds(30);
        algorithm.tryConsume(quota, policy);
        clock.advanceSeconds(29);
        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);
        assertFalse(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldAllowRequestsAsOldEntriesExpireIndividually() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = createPolicy(3, Duration.ofMinutes(1));

        Quota quota = createQuota(policy, 3, START_TIME);

        /*
         * Request 1 -> 10:00:00
         */
        algorithm.tryConsume(quota, policy);

        /*
         * Request 2 -> 10:00:20
         */
        clock.advanceSeconds(20);
        algorithm.tryConsume(quota, policy);

        /*
         * Request 3 -> 10:00:40
         */
        clock.advanceSeconds(20);
        algorithm.tryConsume(quota, policy);

        /*
         * At 10:01:01:
         * Request 1 is outside the sliding window.
         * Requests 2 and 3 are still inside.
         */
        clock.advanceSeconds(21);

        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);

        assertTrue(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldRejectPolicyWithoutWindowDuration() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        TrafficPolicy policy = new TrafficPolicy("sliding-window-policy", "Sliding Window Policy", TrafficPolicyType.SLIDING_WINDOW, PolicyStatus.ACTIVE, 5, 1, null, START_TIME);
        Quota quota = createQuota(policy, 5, START_TIME);

        assertThrows(NullPointerException.class, () -> algorithm.tryConsume(quota, policy));
    }


    @Test
    void shouldPreserveOriginalExpirationWhenWindowDurationIncreases() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm =
                new SlidingWindowTrafficControlAlgorithm(clock);

        TrafficPolicy oldPolicy = createPolicy(2, Duration.ofMinutes(1));
        TrafficPolicy newPolicy = createPolicy(2, Duration.ofMinutes(5));

        Quota quota = createQuota(oldPolicy, 2, START_TIME);

        // Request 1 expires at 10:01:00.
        algorithm.tryConsume(quota, oldPolicy);

        clock.advanceSeconds(30);

        // Request 2 expires at 10:01:30.
        algorithm.tryConsume(quota, oldPolicy);

        // At 10:01:01, request 1 has expired.
        clock.advanceSeconds(31);

        QuotaConsumptionResult result =
                algorithm.tryConsume(quota, newPolicy);

        assertTrue(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldPreserveOriginalExpirationWhenWindowDurationDecreases() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm =
                new SlidingWindowTrafficControlAlgorithm(clock);

        TrafficPolicy oldPolicy = createPolicy(2, Duration.ofMinutes(5));
        TrafficPolicy newPolicy = createPolicy(2, Duration.ofMinutes(1));

        Quota quota = createQuota(oldPolicy, 2, START_TIME);

        // Request 1 expires at 10:05:00.
        algorithm.tryConsume(quota, oldPolicy);

        clock.advanceSeconds(30);

        // Request 2 expires at 10:05:30.
        algorithm.tryConsume(quota, oldPolicy);

        // New requests now use a 1-minute duration.
        clock.advanceSeconds(31);

        // Both old requests are still active under their original policy.
        QuotaConsumptionResult result =
                algorithm.tryConsume(quota, newPolicy);

        assertFalse(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldRemoveExpiredRequestsRegardlessOfExpirationOrder() {

        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm =
                new SlidingWindowTrafficControlAlgorithm(clock);

        TrafficPolicy longWindowPolicy =
                createPolicy(2, Duration.ofMinutes(5));

        TrafficPolicy shortWindowPolicy =
                createPolicy(2, Duration.ofMinutes(1));

        Quota quota = createQuota(longWindowPolicy, 2, START_TIME);

        // First request expires at 10:05:00.
        algorithm.tryConsume(quota, longWindowPolicy);

        clock.advanceSeconds(10);

        // Second request expires at 10:01:10.
        algorithm.tryConsume(quota, shortWindowPolicy);

        // At 10:01:11, the second request is expired,
        // but the first request is still active.
        clock.advanceSeconds(61);

        QuotaConsumptionResult result =
                algorithm.tryConsume(quota, shortWindowPolicy);

        assertTrue(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldExpireRequestAtExactWindowBoundary() {
        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm =
                new SlidingWindowTrafficControlAlgorithm(clock);

        TrafficPolicy policy = createPolicy(1, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, 1, START_TIME);

        assertTrue(algorithm.tryConsume(quota, policy).isConsumed());

        clock.advanceSeconds(60);

        QuotaConsumptionResult result = algorithm.tryConsume(quota, policy);

        assertTrue(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }

    @Test
    void shouldNotExceedCapacityUnderConcurrentRequests() throws Exception {
        MutableClock clock = new MutableClock(START_TIME);
        SlidingWindowTrafficControlAlgorithm algorithm =
                new SlidingWindowTrafficControlAlgorithm(clock);

        int capacity = 10;
        int requestCount = 100;

        TrafficPolicy policy = createPolicy(capacity, Duration.ofMinutes(1));
        Quota quota = createQuota(policy, capacity, START_TIME);

        try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
            List<Future<Boolean>> results = new ArrayList<>();

            for (int i = 0; i < requestCount; i++) {
                results.add(executor.submit(
                        () -> algorithm.tryConsume(quota, policy).isConsumed()
                ));
            }

            long allowedRequests = 0;

            for (Future<Boolean> result : results) {
                if (result.get()) {
                    allowedRequests++;
                }
            }

            assertEquals(capacity, allowedRequests);
        }
    }


    private TrafficPolicy createPolicy(long capacity, Duration windowDuration) {
        return new TrafficPolicy("sliding-window-policy", "Sliding Window Policy", TrafficPolicyType.SLIDING_WINDOW, PolicyStatus.ACTIVE, capacity, 1, windowDuration, START_TIME);
    }

    private Quota createQuota(TrafficPolicy policy, long availableCapacity, Instant createdAt) {
        return new Quota(createQuotaKey(), policy.getCapacity(), availableCapacity, createdAt);
    }

    private QuotaKey createQuotaKey() {

        return new QuotaKey("sliding-window-policy", new TrafficSubject("user-123", TrafficSubjectType.USER), "/api/orders");
    }

    private static class MutableClock extends Clock {

        private Instant currentTime;

        private MutableClock(Instant currentTime) {
            this.currentTime = currentTime;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return currentTime;
        }

        private void advanceSeconds(long seconds) {
            currentTime = currentTime.plusSeconds(seconds);
        }
    }
}
