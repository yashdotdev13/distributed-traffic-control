package com.example.trafficclient.dto;

public record TrafficEvaluationResponse(
        String status,
        String reason,
        Long remainingCapacity
) {
}
