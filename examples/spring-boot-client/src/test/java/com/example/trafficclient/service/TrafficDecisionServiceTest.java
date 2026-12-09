package com.example.trafficclient.service;

import com.example.trafficclient.client.TrafficControlClient;
import com.example.trafficclient.dto.TrafficEvaluationRequest;
import com.example.trafficclient.dto.TrafficEvaluationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TrafficDecisionServiceTest {

    private TrafficControlClient client;
    private TrafficDecisionService service;

    @BeforeEach
    void setUp() {
        client = mock(TrafficControlClient.class);
        service = new TrafficDecisionService(client);
    }

    @Test
    void shouldAllowRequestWhenDecisionIsAllowed() {
        var request = mock(TrafficEvaluationRequest.class);
        var response = new TrafficEvaluationResponse("ALLOWED", "Within limit", 10L);

        when(client.evaluate(request)).thenReturn(response);

        var decision = service.evaluate(request);

        assertEquals("ALLOWED", decision.status());
        assertDoesNotThrow(() -> service.enforce(decision));
    }

    @Test
    void shouldRejectRequestWhenDecisionIsRejected() {
        var request = mock(TrafficEvaluationRequest.class);
        var response = new TrafficEvaluationResponse("REJECTED", "Limit exceeded", 0L);

        when(client.evaluate(request)).thenReturn(response);

        var decision = service.evaluate(request);

        assertThrows(
                TrafficRejectedException.class,
                () -> service.enforce(decision)
        );
    }

    @Test
    void shouldRejectInvalidResponse() {
        var request = mock(TrafficEvaluationRequest.class);

        when(client.evaluate(request)).thenReturn(null);

        assertThrows(
                IllegalStateException.class,
                () -> service.evaluate(request)
        );
    }

    @Test
    void shouldPropagateServiceCommunicationFailure() {
        var request = mock(TrafficEvaluationRequest.class);

        when(client.evaluate(request))
                .thenThrow(new ResourceAccessException("Connection refused"));

        assertThrows(
                ResourceAccessException.class,
                () -> service.evaluate(request)
        );
    }

}
