package com.example.trafficclient.controller;

import java.time.Instant;
import java.util.UUID;

import com.example.trafficclient.dto.TrafficEvaluationRequest;
import com.example.trafficclient.dto.TrafficEvaluationResponse;
import com.example.trafficclient.service.TrafficDecisionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final TrafficDecisionService decisionService;

    public OrderController(TrafficDecisionService decisionService) {
        this.decisionService = decisionService;
    }

    @PostMapping
    public ResponseEntity<String> createOrder(
            @RequestHeader("X-User-Id") String userId) {

        TrafficEvaluationRequest request =
                new TrafficEvaluationRequest(
                        UUID.randomUUID().toString(),
                        new TrafficEvaluationRequest.Subject(userId, "USER"),
                        "/api/orders",
                        Instant.now()
                );

        TrafficEvaluationResponse decision =
                decisionService.evaluate(request);

        decisionService.enforce(decision);

        // Simulated business operation: order creation.
        return ResponseEntity.ok("Order created successfully for user: " + userId);
    }

}
