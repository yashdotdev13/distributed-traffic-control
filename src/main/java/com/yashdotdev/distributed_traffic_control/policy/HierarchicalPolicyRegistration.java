package com.yashdotdev.distributed_traffic_control.policy;

import java.util.Objects;

public record HierarchicalPolicyRegistration(
        PolicyScope scope,
        TrafficPolicy policy
) {

    public HierarchicalPolicyRegistration {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
    }
}