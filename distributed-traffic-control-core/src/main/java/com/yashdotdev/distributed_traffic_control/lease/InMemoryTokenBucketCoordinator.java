package com.yashdotdev.distributed_traffic_control.lease;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryTokenBucketCoordinator implements TokenBucketCoordinator {

    private static final class Bucket {
        private double tokens;
        private Instant lastRefill;
        private long refillRate;

        private Bucket(long capacity, long refillRate, Instant now) {
            this.tokens = capacity;
            this.refillRate = refillRate;
            this.lastRefill = now;
        }
    }

    private final Map<GlobalCapacityKey, Bucket> buckets = new ConcurrentHashMap<>();

    @Override
    public long tryConsume(
            GlobalCapacityKey capacityKey,
            long capacity,
            long refillRate,
            Instant currentTime) {

        Objects.requireNonNull(capacityKey, "capacityKey must not be null");
        Objects.requireNonNull(currentTime, "currentTime must not be null");

        if (capacity <= 0 || refillRate <= 0) {
            throw new IllegalArgumentException(
                    "Capacity and refill rate must be positive");
        }

        Bucket bucket = buckets.computeIfAbsent(
                capacityKey,
                key -> new Bucket(capacity, refillRate, currentTime));

        synchronized (bucket) {
            if (currentTime.isAfter(bucket.lastRefill)) {
                Duration elapsed = Duration.between(bucket.lastRefill, currentTime);

                double elapsedSeconds =
                        elapsed.getSeconds() + elapsed.getNano() / 1_000_000_000.0;

                double refilledTokens = elapsedSeconds * bucket.refillRate;

                bucket.tokens = Math.min(
                        capacity,
                        bucket.tokens + refilledTokens);

                bucket.lastRefill = currentTime;
            }

            // Apply capacity changes immediately.
            bucket.tokens = Math.min(bucket.tokens, capacity);

            // Apply the new refill rate after accounting for elapsed time.
            bucket.refillRate = refillRate;

            if (bucket.tokens < 1.0) {
                return -1L;
            }

            bucket.tokens -= 1.0;

            return (long) Math.floor(bucket.tokens);
        }
    }
}
