package com.example.consumer;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficDecision;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/traffic")
public class TrafficController {

    private final TrafficControlService trafficControlService;

    public TrafficController(TrafficControlService trafficControlService) {
        this.trafficControlService = trafficControlService;
    }

    @PostMapping("/check")
    public TrafficDecision checkTraffic(
            @RequestHeader("X-User-Id") String userId) {

        TrafficRequest request = new TrafficRequest(
                UUID.randomUUID().toString(),
                new TrafficSubject(userId, TrafficSubjectType.USER),
                "/api/orders",
                Instant.now()
        );

        return trafficControlService.evaluate(request);
    }
}