package com.yashdotdev.distributed_traffic_control.policy;

import java.time.Instant;
import java.util.Objects;

public record PolicyChangeEvent(
        PolicyChangeType changeType,
        PolicyScope scope,
        String resource,
        String policyId,
        long version,
        Instant occurredAt
) {

    public PolicyChangeEvent {
        Objects.requireNonNull(changeType, "changeType must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");

        if (version < 0) {
            throw new IllegalArgumentException("version must not be negative");
        }
    }
}