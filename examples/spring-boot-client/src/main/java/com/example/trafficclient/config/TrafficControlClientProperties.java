package com.example.trafficclient.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "traffic-control.client")
public record TrafficControlClientProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout
) {
}
