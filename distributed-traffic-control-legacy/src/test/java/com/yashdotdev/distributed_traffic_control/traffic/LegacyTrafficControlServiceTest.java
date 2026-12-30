package com.yashdotdev.distributed_traffic_control.traffic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

class LegacyTrafficControlServiceTest {

    @Test
    void shouldDelegateEvaluationToTrafficDecisionEngine() {

        TrafficDecisionEngine engine = mock(TrafficDecisionEngine.class);
        TrafficRequest request = mock(TrafficRequest.class);
        TrafficDecision expectedDecision = mock(TrafficDecision.class);

        when(engine.evaluate(request)).thenReturn(expectedDecision);

        LegacyTrafficControlService service =
                new LegacyTrafficControlService(engine);

        TrafficDecision actualDecision = service.evaluate(request);

        assertSame(expectedDecision, actualDecision);
        verify(engine).evaluate(request);
    }

    @Test
    void shouldRejectNullRequest() {

        TrafficDecisionEngine engine = mock(TrafficDecisionEngine.class);

        LegacyTrafficControlService service =
                new LegacyTrafficControlService(engine);

        org.junit.jupiter.api.Assertions.assertThrows(
                NullPointerException.class,
                () -> service.evaluate(null)
        );
    }
}
