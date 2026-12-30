package com.yashdotdev.distributed_traffic_control.quota;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public class Quota {

    private final QuotaKey quotaKey;
    private long capacity;
    private long availableCapacity;
    private long appliedRefillRate;
    private long consumedCapacity;
    private Instant lastRefilledAt;
    private Instant windowStartedAt;
    private Duration appliedWindowDuration;

    public Quota(
            QuotaKey quotaKey,
            long capacity,
            long availableCapacity,
            Instant lastRefilledAt) {
        this(quotaKey, capacity, availableCapacity, lastRefilledAt, lastRefilledAt);
    }

    public Quota(
            QuotaKey quotaKey,
            long capacity,
            long availableCapacity,
            Instant lastRefilledAt,
            Instant windowStartedAt) {

        this.quotaKey = Objects.requireNonNull(
                quotaKey, "quotaKey must not be null");

        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "capacity must be greater than zero");
        }

        if (availableCapacity < 0 || availableCapacity > capacity) {
            throw new IllegalArgumentException(
                    "availableCapacity must be between zero and capacity");
        }

        this.capacity = capacity;
        this.availableCapacity = availableCapacity;
        this.consumedCapacity = capacity - availableCapacity;

        this.lastRefilledAt = Objects.requireNonNull(
                lastRefilledAt, "lastRefilledAt must not be null");

        this.windowStartedAt = Objects.requireNonNull(
                windowStartedAt, "windowStartedAt must not be null");
    }

    public QuotaKey getQuotaKey() {
        return quotaKey;
    }

    public long getCapacity() {
        return capacity;
    }

    public long getAvailableCapacity() {
        return availableCapacity;
    }

    public long getAppliedRefillRate() {
        return appliedRefillRate;
    }

    public long getConsumedCapacity() {
        return consumedCapacity;
    }

    public Instant getLastRefilledAt() {
        return lastRefilledAt;
    }

    public Instant getWindowStartedAt() {
        return windowStartedAt;
    }

    public Duration getAppliedWindowDuration() {
        return appliedWindowDuration;
    }

    public boolean hasAvailableCapacity() {
        return availableCapacity > 0;
    }

    public boolean hasRefillRate(long refillRate) {
        return appliedRefillRate == refillRate;
    }

    public void consume() {
        if (!hasAvailableCapacity()) {
            throw new IllegalStateException(
                    "quota has no available capacity");
        }

        consumedCapacity++;
        availableCapacity--;
    }

    /**
     * Updates quota capacity without granting previously consumed capacity.
     *
     * If capacity decreases below the amount already consumed, the quota
     * remains exhausted until sufficient capacity is restored through
     * refill or window reset.
     */
    public void updateCapacity(long newCapacity) {
        if (newCapacity <= 0) {
            throw new IllegalArgumentException(
                    "capacity must be greater than zero");
        }

        this.capacity = newCapacity;
        this.availableCapacity = Math.max(
                0, newCapacity - consumedCapacity);
    }

    /**
     * Refills available capacity while preserving the configured capacity.
     */
    public void refill(long tokens, Instant refilledAt) {
        if (tokens <= 0) {
            return;
        }

        consumedCapacity = Math.max(0, consumedCapacity - tokens);
        availableCapacity = Math.max(0, capacity - consumedCapacity);
        lastRefilledAt = Objects.requireNonNull(
                refilledAt, "refilledAt must not be null");
    }

    /**
     * Resets the quota for a new fixed window.
     */
    public void resetWindow(Instant windowStartedAt) {
        this.consumedCapacity = 0;
        this.availableCapacity = capacity;

        this.windowStartedAt = Objects.requireNonNull(
                windowStartedAt, "windowStartedAt must not be null");
    }

    public void updateRefillRate(long newRefillRate, Instant updatedAt) {
        if (newRefillRate <= 0) {
            throw new IllegalArgumentException(
                    "refillRate must be greater than zero");
        }

        Objects.requireNonNull(updatedAt, "updatedAt must not be null");

        this.appliedRefillRate = newRefillRate;
        this.lastRefilledAt = updatedAt;
    }

    public void transitionRefillRate(long newRefillRate, Instant updatedAt) {
        if (newRefillRate <= 0) {
            throw new IllegalArgumentException(
                    "refillRate must be greater than zero");
        }

        Objects.requireNonNull(updatedAt, "updatedAt must not be null");

        if (updatedAt.isBefore(lastRefilledAt)) {
            throw new IllegalArgumentException(
                    "updatedAt must not be before lastRefilledAt");
        }

        long elapsedSeconds =
                Duration.between(lastRefilledAt, updatedAt).getSeconds();

        if (elapsedSeconds > 0) {
            long tokensToAdd;

            try {
                tokensToAdd = Math.multiplyExact(
                        elapsedSeconds, appliedRefillRate);
            } catch (ArithmeticException exception) {
                tokensToAdd = Long.MAX_VALUE;
            }

            refill(tokensToAdd, updatedAt);
        }

        this.appliedRefillRate = newRefillRate;
        this.lastRefilledAt = updatedAt;
    }

    public boolean hasWindowDuration(Duration windowDuration) {
        return Objects.equals(appliedWindowDuration, windowDuration);
    }

    public void updateWindowDuration(
            Duration newWindowDuration,
            Instant updatedAt) {

        Objects.requireNonNull(
                newWindowDuration, "windowDuration must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");

        if (newWindowDuration.isZero() || newWindowDuration.isNegative()) {
            throw new IllegalArgumentException(
                    "windowDuration must be greater than zero");
        }

        if (updatedAt.isBefore(windowStartedAt)) {
            throw new IllegalArgumentException(
                    "updatedAt must not be before windowStartedAt");
        }

        this.appliedWindowDuration = newWindowDuration;
        this.windowStartedAt = updatedAt;
    }
}
