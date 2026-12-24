package com.yashdotdev.distributed_traffic_control.quota;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class QuotaTest {

    private static final Instant START_TIME =
            Instant.parse("2026-09-02T10:00:00Z");

    private Quota createQuota(long capacity) {
        QuotaKey key = new QuotaKey(
                "test-policy",
                new TrafficSubject("user-123", TrafficSubjectType.USER),
                "/api/orders"
        );

        return new Quota(key, capacity, capacity, START_TIME);
    }

    @Test
    void shouldPreserveConsumedCapacityWhenCapacityIncreases() {
        Quota quota = createQuota(100);

        for (int i = 0; i < 40; i++) {
            quota.consume();
        }

        quota.updateCapacity(150);

        assertEquals(150, quota.getCapacity());
        assertEquals(110, quota.getAvailableCapacity());
    }

    @Test
    void shouldPreserveConsumedCapacityWhenCapacityDecreases() {
        Quota quota = createQuota(100);

        for (int i = 0; i < 70; i++) {
            quota.consume();
        }

        quota.updateCapacity(50);

        assertEquals(50, quota.getCapacity());
        assertEquals(0, quota.getAvailableCapacity());
    }

    @Test
    void shouldRemainExhaustedUntilConsumptionFallsBelowReducedCapacity() {
        Quota quota = createQuota(100);

        for (int i = 0; i < 70; i++) {
            quota.consume();
        }

        quota.updateCapacity(50);
        quota.refill(10, START_TIME.plusSeconds(10));

        assertEquals(0, quota.getAvailableCapacity());

        quota.refill(15, START_TIME.plusSeconds(25));

        assertEquals(5, quota.getAvailableCapacity());
    }

    @Test
    void shouldNotExceedCapacityAfterRepeatedRefills() {
        Quota quota = createQuota(10);

        for (int i = 0; i < 5; i++) {
            quota.consume();
        }

        quota.refill(3, START_TIME.plusSeconds(5));
        quota.refill(10, START_TIME.plusSeconds(10));

        assertEquals(10, quota.getAvailableCapacity());
    }

    @Test
    void shouldResetConsumptionWhenWindowResets() {
        Quota quota = createQuota(100);

        for (int i = 0; i < 40; i++) {
            quota.consume();
        }

        quota.updateCapacity(150);
        quota.resetWindow(START_TIME.plusSeconds(60));

        assertEquals(150, quota.getCapacity());
        assertEquals(150, quota.getAvailableCapacity());
        assertEquals(
                START_TIME.plusSeconds(60),
                quota.getWindowStartedAt()
        );
    }

    @Test
    void shouldSaturateRefillWhenTransitionRefillCalculationOverflows() {
        Quota quota = createQuota(10);

        quota.updateRefillRate(Long.MAX_VALUE, START_TIME);

        quota.consume();
        quota.consume();
        quota.consume();

        Instant updatedAt = START_TIME.plusSeconds(2);

        quota.transitionRefillRate(Long.MAX_VALUE, updatedAt);

        assertEquals(10, quota.getCapacity());
        assertEquals(10, quota.getAvailableCapacity());
        assertEquals(Long.MAX_VALUE, quota.getAppliedRefillRate());
        assertEquals(updatedAt, quota.getLastRefilledAt());
    }

    @Test
    void shouldRejectNonPositiveUpdatedCapacity() {
        Quota quota = createQuota(100);

        assertThrows(
                IllegalArgumentException.class,
                () -> quota.updateCapacity(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> quota.updateCapacity(-1)
        );
    }
}

