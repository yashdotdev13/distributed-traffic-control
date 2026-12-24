package com.yashdotdev.distributed_traffic_control.quota;


import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryQuotaCoordinatorTest {

    private static final Instant START_TIME = Instant.parse("2026-09-02T10:00:00Z");

    @Test
    void shouldResolveAndExecuteTokenBucketAlgorithm() {

        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        TrafficPolicy policy = new TrafficPolicy("token-bucket-policy", "Token Bucket Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 3, 1, START_TIME);
        QuotaKey quotaKey = createQuotaKey("token-bucket-policy");
        QuotaConsumptionResult first = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult second = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult third = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult fourth = coordinator.tryConsume(quotaKey, policy);

        assertTrue(first.isConsumed());
        assertEquals(2, first.getRemainingCapacity());

        assertTrue(second.isConsumed());
        assertEquals(1, second.getRemainingCapacity());

        assertTrue(third.isConsumed());
        assertEquals(0, third.getRemainingCapacity());

        assertFalse(fourth.isConsumed());
        assertEquals(0, fourth.getRemainingCapacity());
    }

    @Test
    void shouldResolveAndExecuteFixedWindowAlgorithm() {

        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        TrafficPolicy policy = new TrafficPolicy("fixed-window-policy", "Fixed Window Policy", TrafficPolicyType.FIXED_WINDOW, PolicyStatus.ACTIVE, 2, 1, Duration.ofMinutes(1), START_TIME);
        QuotaKey quotaKey = createQuotaKey("fixed-window-policy");
        QuotaConsumptionResult first = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult second = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult third = coordinator.tryConsume(quotaKey, policy);

        assertTrue(first.isConsumed());
        assertEquals(1, first.getRemainingCapacity());

        assertTrue(second.isConsumed());
        assertEquals(0, second.getRemainingCapacity());

        assertFalse(third.isConsumed());
        assertEquals(0, third.getRemainingCapacity());

        clock.advanceSeconds(60);
        QuotaConsumptionResult afterWindow = coordinator.tryConsume(quotaKey, policy);
        assertTrue(afterWindow.isConsumed());
        assertEquals(1, afterWindow.getRemainingCapacity());
    }

    @Test
    void shouldResolveAndExecuteSlidingWindowAlgorithm() {

        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        TrafficPolicy policy = new TrafficPolicy("sliding-window-policy", "Sliding Window Policy", TrafficPolicyType.SLIDING_WINDOW, PolicyStatus.ACTIVE, 2, 1, Duration.ofMinutes(1), START_TIME);
        QuotaKey quotaKey = createQuotaKey("sliding-window-policy");
        QuotaConsumptionResult first = coordinator.tryConsume(quotaKey, policy);
        clock.advanceSeconds(20);
        QuotaConsumptionResult second = coordinator.tryConsume(quotaKey, policy);
        QuotaConsumptionResult third = coordinator.tryConsume(quotaKey, policy);
        assertTrue(first.isConsumed());
        assertEquals(1, first.getRemainingCapacity());
        assertTrue(second.isConsumed());
        assertEquals(0, second.getRemainingCapacity());
        assertFalse(third.isConsumed());
        assertEquals(0, third.getRemainingCapacity());

        /*
         * At this point:
         *
         * Request 1 -> 10:00:00
         * Request 2 -> 10:00:20
         *
         * Move to 10:01:01.
         * Request 1 is now outside the sliding window,
         * while request 2 is still inside.
         */
        clock.advanceSeconds(41);

        QuotaConsumptionResult afterOldRequestExpires = coordinator.tryConsume(quotaKey, policy);
        assertTrue(afterOldRequestExpires.isConsumed());
        assertEquals(0, afterOldRequestExpires.getRemainingCapacity());
    }


    @Test
    void shouldApplyIncreasedCapacityToExistingQuota() {
        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey("dynamic-capacity-policy");

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "dynamic-capacity-policy",
                "Dynamic Capacity Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                3,
                1,
                START_TIME
        );

        coordinator.tryConsume(quotaKey, initialPolicy);
        coordinator.tryConsume(quotaKey, initialPolicy);

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "dynamic-capacity-policy",
                "Dynamic Capacity Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                5,
                1,
                START_TIME
        );

        QuotaConsumptionResult result =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertTrue(result.isConsumed());
        assertEquals(2, result.getRemainingCapacity());
    }

    @Test
    void shouldNotGrantAdditionalCapacityWhenPolicyCapacityDecreases() {
        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey("reduced-capacity-policy");

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "reduced-capacity-policy",
                "Reduced Capacity Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                5,
                1,
                START_TIME
        );

        for (int i = 0; i < 4; i++) {
            assertTrue(coordinator.tryConsume(quotaKey, initialPolicy).isConsumed());
        }

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "reduced-capacity-policy",
                "Reduced Capacity Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                2,
                1,
                START_TIME
        );

        QuotaConsumptionResult result =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertFalse(result.isConsumed());
        assertEquals(0, result.getRemainingCapacity());
    }


    @Test
    void shouldApplyNewRefillRateOnlyAfterPolicyUpdate() {
        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey("refill-rate-policy");

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "refill-rate-policy",
                "Refill Rate Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                2,
                START_TIME
        );

        // Consume 80 tokens, leaving 20.
        for (int i = 0; i < 80; i++) {
            coordinator.tryConsume(quotaKey, initialPolicy);
        }

        // Five seconds at the old rate: 5 * 2 = 10 tokens.
        clock.advanceSeconds(5);

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "refill-rate-policy",
                "Refill Rate Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                START_TIME
        );

        // 20 + 10 - 1 = 29.
        QuotaConsumptionResult updateResult =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertTrue(updateResult.isConsumed());
        assertEquals(29, updateResult.getRemainingCapacity());

        // Two seconds at the new rate: 2 * 10 = 20 tokens.
        clock.advanceSeconds(2);

        // 29 + 20 - 1 = 48.
        QuotaConsumptionResult nextResult =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertTrue(nextResult.isConsumed());
        assertEquals(48, nextResult.getRemainingCapacity());
    }


    @Test
    void shouldPreserveConsumptionWhenFixedWindowDurationChanges() {
        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey("dynamic-window-policy");

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "dynamic-window-policy",
                "Dynamic Window Policy",
                TrafficPolicyType.FIXED_WINDOW,
                PolicyStatus.ACTIVE,
                5,
                1,
                Duration.ofMinutes(1),
                START_TIME
        );

        // Consume 3 out of 5 requests.
        for (int i = 0; i < 3; i++) {
            assertTrue(coordinator.tryConsume(quotaKey, initialPolicy).isConsumed());
        }

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "dynamic-window-policy",
                "Dynamic Window Policy",
                TrafficPolicyType.FIXED_WINDOW,
                PolicyStatus.ACTIVE,
                5,
                1,
                Duration.ofMinutes(2),
                START_TIME
        );

        QuotaConsumptionResult result =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertTrue(result.isConsumed());
        assertEquals(1, result.getRemainingCapacity());
    }

    @Test
    void shouldResetExpiredOldWindowBeforeApplyingNewDuration() {
        MutableClock clock = new MutableClock(START_TIME);
        InMemoryQuotaCoordinator coordinator = new InMemoryQuotaCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey("expired-window-policy");

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "expired-window-policy",
                "Expired Window Policy",
                TrafficPolicyType.FIXED_WINDOW,
                PolicyStatus.ACTIVE,
                5,
                1,
                Duration.ofMinutes(1),
                START_TIME
        );

        // Consume 3 requests.
        for (int i = 0; i < 3; i++) {
            assertTrue(coordinator.tryConsume(quotaKey, initialPolicy).isConsumed());
        }

        // Old one-minute window has expired.
        clock.advanceSeconds(61);

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "expired-window-policy",
                "Expired Window Policy",
                TrafficPolicyType.FIXED_WINDOW,
                PolicyStatus.ACTIVE,
                5,
                1,
                Duration.ofMinutes(2),
                START_TIME
        );

        QuotaConsumptionResult result =
                coordinator.tryConsume(quotaKey, updatedPolicy);

        assertTrue(result.isConsumed());
        assertEquals(4, result.getRemainingCapacity());
    }

    private QuotaKey createQuotaKey(String policyId) {
        return new QuotaKey(policyId, new TrafficSubject("user-123", TrafficSubjectType.USER), "/api/orders");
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

