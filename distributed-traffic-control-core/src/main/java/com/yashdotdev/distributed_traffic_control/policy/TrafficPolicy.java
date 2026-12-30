package com.yashdotdev.distributed_traffic_control.policy;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public class TrafficPolicy {

    private final String policyId;
    private final String name;
    private final TrafficPolicyType type;
    private final PolicyStatus status;
    private final long capacity;
    private final long refillRate;
    private final Duration windowDuration;
    private final Instant createdAt;
    private final long version;

    // Backward-compatible constructor
    public TrafficPolicy(
            String policyId,
            String name,
            TrafficPolicyType type,
            PolicyStatus status,
            long capacity,
            long refillRate,
            Instant createdAt) {

        this(policyId, name, type, status, capacity, refillRate,
                null, createdAt, 1);
    }

    // Backward-compatible constructor
    public TrafficPolicy(
            String policyId,
            String name,
            TrafficPolicyType type,
            PolicyStatus status,
            long capacity,
            long refillRate,
            Duration windowDuration,
            Instant createdAt) {

        this(policyId, name, type, status, capacity, refillRate,
                windowDuration, createdAt, 1);
    }

    // Constructor supporting explicit policy version
    public TrafficPolicy(
            String policyId,
            String name,
            TrafficPolicyType type,
            PolicyStatus status,
            long capacity,
            long refillRate,
            Duration windowDuration,
            Instant createdAt,
            long version) {

        this.policyId = Objects.requireNonNull(
                policyId, "policyId must not be null");
        this.name = Objects.requireNonNull(
                name, "name must not be null");
        this.type = Objects.requireNonNull(
                type, "type must not be null");
        this.status = Objects.requireNonNull(
                status, "status must not be null");

        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "capacity must be greater than zero");
        }

        if (refillRate <= 0) {
            throw new IllegalArgumentException(
                    "refillRate must be greater than zero");
        }

        if (version < 1) {
            throw new IllegalArgumentException(
                    "version must be greater than or equal to 1");
        }

        if (windowDuration != null
                && (windowDuration.isZero() || windowDuration.isNegative())) {
            throw new IllegalArgumentException(
                    "windowDuration must be greater than zero");
        }

        this.capacity = capacity;
        this.refillRate = refillRate;
        this.windowDuration = windowDuration;
        this.createdAt = Objects.requireNonNull(
                createdAt, "createdAt must not be null");
        this.version = version;
    }

    public String getPolicyId() {
        return policyId;
    }

    public String getName() {
        return name;
    }

    public TrafficPolicyType getType() {
        return type;
    }

    public PolicyStatus getStatus() {
        return status;
    }

    public long getCapacity() {
        return capacity;
    }

    public long getRefillRate() {
        return refillRate;
    }

    public Duration getWindowDuration() {
        return windowDuration;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }

    public boolean isActive() {
        return status == PolicyStatus.ACTIVE;
    }

    public TrafficPolicy withVersion(long newVersion) {
        return new TrafficPolicy(
                policyId,
                name,
                type,
                status,
                capacity,
                refillRate,
                windowDuration,
                createdAt,
                newVersion
        );
    }

    public TrafficPolicy withStatus(PolicyStatus newStatus) {
        Objects.requireNonNull(newStatus, "status must not be null");

        if (status == newStatus) {
            return this;
        }

        return new TrafficPolicy(
                policyId,
                name,
                type,
                newStatus,
                capacity,
                refillRate,
                windowDuration,
                createdAt,
                version + 1
        );
    }
}