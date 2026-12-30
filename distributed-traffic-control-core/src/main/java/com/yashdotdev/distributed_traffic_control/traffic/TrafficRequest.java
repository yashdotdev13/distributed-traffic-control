package com.yashdotdev.distributed_traffic_control.traffic;

import java.time.Instant;
import java.util.Objects;

public class TrafficRequest {

    private final String requestId;
    private final TrafficSubject subject;
    private final String tenantId;
    private final String resource;
    private final Instant requestedAt;

    // Backward-compatible constructor
    public TrafficRequest(
            String requestId,
            TrafficSubject subject,
            String resource,
            Instant requestedAt) {
        this(requestId, subject, null, resource, requestedAt);
    }

    public TrafficRequest(
            String requestId,
            TrafficSubject subject,
            String tenantId,
            String resource,
            Instant requestedAt) {

        this.requestId = Objects.requireNonNull(
                requestId, "requestId must not be null");
        this.subject = Objects.requireNonNull(
                subject, "subject must not be null");

        if (tenantId != null && tenantId.isBlank()) {
            throw new IllegalArgumentException(
                    "tenantId must not be blank");
        }

        this.tenantId = tenantId;
        this.resource = Objects.requireNonNull(
                resource, "resource must not be null");
        this.requestedAt = Objects.requireNonNull(
                requestedAt, "requestedAt must not be null");
    }

    public String getRequestId() {
        return requestId;
    }

    public TrafficSubject getSubject() {
        return subject;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getResource() {
        return resource;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }
}