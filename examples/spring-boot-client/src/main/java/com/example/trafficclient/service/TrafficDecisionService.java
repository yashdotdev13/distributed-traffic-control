package com.example.trafficclient.service;

import com.example.trafficclient.client.TrafficControlClient;
import com.example.trafficclient.dto.TrafficEvaluationRequest;
import com.example.trafficclient.dto.TrafficEvaluationResponse;
import org.springframework.stereotype.Service;

@Service
public class TrafficDecisionService {

    private final TrafficControlClient client;

    public TrafficDecisionService(TrafficControlClient client) {
        this.client = client;
    }

    public TrafficEvaluationResponse evaluate(TrafficEvaluationRequest request) {
        TrafficEvaluationResponse response = client.evaluate(request);

        if (response == null || response.status() == null) {
            throw new IllegalStateException(
                    "Traffic control service returned an invalid response");
        }

        return response;
    }

    public void enforce(TrafficEvaluationResponse decision) {
        if (!"ALLOWED".equalsIgnoreCase(decision.status())) {
            throw new TrafficRejectedException(
                    "Request rejected by distributed traffic control");
        }
    }

}
