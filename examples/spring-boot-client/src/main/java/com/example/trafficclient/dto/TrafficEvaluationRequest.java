package com.example.trafficclient.dto;

import java.time.Instant;

public record TrafficEvaluationRequest(
        String requestId,
        Subject subject,
        String resource,
        Instant requestedAt
) {

    public record Subject(
            String subjectId,
            String type
    ) {
    }

}
