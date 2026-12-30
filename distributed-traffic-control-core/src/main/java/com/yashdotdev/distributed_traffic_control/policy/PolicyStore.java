package com.yashdotdev.distributed_traffic_control.policy;

import java.util.List;
import java.util.Optional;

/**
 * Defines storage operations for traffic policies.
 *
 * Implementations may use in-memory or persistent storage.
 */
public interface PolicyStore {

    void registerPolicy(String resource, TrafficPolicy policy);

    Optional<TrafficPolicy> findPolicy(String resource);

    List<PolicyRegistration> findAllPolicies();

    void removePolicy(String resource);

    void setDefaultPolicy(TrafficPolicy policy);

    Optional<TrafficPolicy> findDefaultPolicy();

    /**
     * Initializes the default policy only when one does not already exist.
     * Persistent stores should override this with an atomic implementation.
     */
    default void initializeDefaultPolicy(TrafficPolicy policy) {
        if (findDefaultPolicy().isEmpty()) {
            setDefaultPolicy(policy);
        }
    }

    void registerPolicy(PolicyScope scope, TrafficPolicy policy);

    Optional<TrafficPolicy> findPolicy(PolicyScope scope);

    void removePolicy(PolicyScope scope);

    boolean updatePolicyIfVersionMatches(
            String resource,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy);

    boolean updatePolicyIfVersionMatches(
            PolicyScope scope,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy);

}