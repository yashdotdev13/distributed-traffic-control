package com.yashdotdev.distributed_traffic_control.allocation;

import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.Quota;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class TokenBucketAlgorithmTest {

    private static final Instant START_TIME =
            Instant.parse("2026-09-02T10:00:00Z");

    @Test
    void shouldApplyNewRefillRateOnlyAfterPolicyUpdate() {
        MutableClock clock = new MutableClock(START_TIME);
        TokenBucketAlgorithm algorithm = new TokenBucketAlgorithm(clock);

        TrafficPolicy initialPolicy = createPolicy(100, 2);
        Quota quota = new Quota(createQuotaKey(), 100, 20, START_TIME);
        quota.updateRefillRate(2, START_TIME);

        // Five seconds at the old rate: 5 * 2 = 10.
        clock.advanceSeconds(5);

        TrafficPolicy updatedPolicy = createPolicy(100, 10);

        algorithm.tryConsume(quota, updatedPolicy);

        // 20 + 10 - 1 = 29.
        assertEquals(29, quota.getAvailableCapacity());

        // Two seconds at the new rate: 2 * 10 = 20.
        clock.advanceSeconds(2);

        algorithm.tryConsume(quota, updatedPolicy);

        // 29 + 20 - 1 = 48.
        assertEquals(48, quota.getAvailableCapacity());
    }

    private TrafficPolicy createPolicy(long capacity, long refillRate) {
        return new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                capacity,
                refillRate,
                START_TIME
        );
    }

    private QuotaKey createQuotaKey() {
        return new QuotaKey(
                "test-policy",
                new TrafficSubject("user-123", TrafficSubjectType.USER),
                "/api/orders"
        );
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

