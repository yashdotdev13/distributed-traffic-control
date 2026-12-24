package com.yashdotdev.distributed_traffic_control.traffic;

import java.util.Objects;

public class TrafficDecision {

    private final TrafficDecisionStatus status;
    private final String reason;
    private final long remainingCapacity;

    public TrafficDecision(
            TrafficDecisionStatus status,
            String reason,
            long remainingCapacity) {

        this.status = Objects.requireNonNull(
                status, "status must not be null");
        this.reason = reason;

        if (remainingCapacity < 0) {
            throw new IllegalArgumentException(
                    "remainingCapacity must not be negative");
        }

        this.remainingCapacity = remainingCapacity;
    }

    public TrafficDecisionStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public long getRemainingCapacity() {
        return remainingCapacity;
    }

    public boolean isAllowed() {
        return status == TrafficDecisionStatus.ALLOWED;
    }
}