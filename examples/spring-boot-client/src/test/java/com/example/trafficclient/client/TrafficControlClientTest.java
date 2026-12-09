package com.example.trafficclient.client;

import com.example.trafficclient.dto.TrafficEvaluationRequest;
import com.example.trafficclient.dto.TrafficEvaluationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TrafficControlClientTest {

    private MockRestServiceServer server;
    private TrafficControlClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();

        server = MockRestServiceServer.bindTo(builder).build();

        client = new TrafficControlClient(
                builder.baseUrl("http://localhost:8081").build()
        );
    }

    @Test
    void shouldSendEvaluationRequestAndDeserializeAllowedResponse() {
        server.expect(requestTo("http://localhost:8081/api/v1/traffic/evaluate"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess("""
                        {
                          "status": "ALLOWED",
                          "reason": "Within limit",
                          "remainingCapacity": 10
                        }
                        """, MediaType.APPLICATION_JSON));

        var request = new TrafficEvaluationRequest(
                "request-001",
                new TrafficEvaluationRequest.Subject("user-123", "USER"),
                "/api/orders",
                Instant.parse("2026-12-09T10:00:00Z")
        );

        TrafficEvaluationResponse response = client.evaluate(request);

        assertEquals("ALLOWED", response.status());
        assertEquals("Within limit", response.reason());
        assertEquals(10L, response.remainingCapacity());

        server.verify();
    }
}