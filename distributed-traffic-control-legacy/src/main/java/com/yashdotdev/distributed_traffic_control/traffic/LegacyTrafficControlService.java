package com.yashdotdev.distributed_traffic_control.traffic;

import java.util.Objects;

public class LegacyTrafficControlService implements TrafficControlService {

    private final TrafficDecisionEngine trafficDecisionEngine;

    public LegacyTrafficControlService(TrafficDecisionEngine trafficDecisionEngine) {
        this.trafficDecisionEngine = Objects.requireNonNull(trafficDecisionEngine);
    }

    @Override
    public TrafficDecision evaluate(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return trafficDecisionEngine.evaluate(request);
    }
}