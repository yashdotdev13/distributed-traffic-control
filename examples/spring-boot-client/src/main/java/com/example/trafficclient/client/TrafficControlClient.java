package com.example.trafficclient.client;

import com.example.trafficclient.dto.TrafficEvaluationRequest;
import com.example.trafficclient.dto.TrafficEvaluationResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class TrafficControlClient {

    private final RestClient restClient;

    public TrafficControlClient(RestClient trafficControlRestClient) {
        this.restClient = trafficControlRestClient;
    }

    public TrafficEvaluationResponse evaluate(TrafficEvaluationRequest request) {
        return restClient.post()
                .uri("/api/v1/traffic/evaluate")
                .body(request)
                .retrieve()
                .body(TrafficEvaluationResponse.class);
    }

}
