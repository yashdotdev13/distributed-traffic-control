package com.yashdotdev.distributed_traffic_control.policy;

import java.util.List;
import java.util.Optional;

public interface PolicyManagementService {

    TrafficPolicy registerPolicy(String resource, TrafficPolicy policy);
    Optional<TrafficPolicy> findPolicy(String resource);
    List<PolicyRegistration> findAllPolicies();
    TrafficPolicy updatePolicy(String resource, TrafficPolicy policy);
    TrafficPolicy activatePolicy(String resource);
    TrafficPolicy deactivatePolicy(String resource);
    void removePolicy(String resource);
    void setDefaultPolicy(TrafficPolicy policy);

    TrafficPolicy registerPolicy(PolicyScope scope, TrafficPolicy policy);
    Optional<TrafficPolicy> findPolicy(PolicyScope scope);
    TrafficPolicy updatePolicy(PolicyScope scope, TrafficPolicy policy);
    TrafficPolicy activatePolicy(PolicyScope scope);
    TrafficPolicy deactivatePolicy(PolicyScope scope);
    void removePolicy(PolicyScope scope);
}