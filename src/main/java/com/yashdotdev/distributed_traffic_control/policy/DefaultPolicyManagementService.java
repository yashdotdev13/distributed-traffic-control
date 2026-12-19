package com.yashdotdev.distributed_traffic_control.policy;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class DefaultPolicyManagementService implements PolicyManagementService {

    private final PolicyStore policyStore;

    public DefaultPolicyManagementService(PolicyStore policyStore) {
        this.policyStore = Objects.requireNonNull(
                policyStore,
                "policyStore must not be null"
        );
    }

    @Override
    public TrafficPolicy registerPolicy(String resource, TrafficPolicy policy) {
        policyStore.registerPolicy(resource, policy);
        return policy;
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(String resource) {
        return policyStore.findPolicy(resource);
    }

    @Override
    public List<PolicyRegistration> findAllPolicies() {
        return policyStore.findAllPolicies();
    }

    @Override
    public TrafficPolicy updatePolicy(String resource, TrafficPolicy policy) {
        TrafficPolicy existingPolicy = policyStore.findPolicy(resource)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No policy registered for resource: " + resource
                ));

        TrafficPolicy updatedPolicy = policy.withVersion(existingPolicy.getVersion() + 1);

        policyStore.registerPolicy(resource, updatedPolicy);
        return updatedPolicy;
    }

    @Override
    public TrafficPolicy activatePolicy(String resource) {
        return changePolicyStatus(resource, PolicyStatus.ACTIVE);
    }

    @Override
    public TrafficPolicy deactivatePolicy(String resource) {
        return changePolicyStatus(resource, PolicyStatus.INACTIVE);
    }

    private TrafficPolicy changePolicyStatus(String resource, PolicyStatus status) {
        TrafficPolicy policy = policyStore.findPolicy(resource)
                .orElseThrow(() -> new PolicyNotFoundException(resource));

        TrafficPolicy updatedPolicy = policy.withStatus(status);
        policyStore.registerPolicy(resource, updatedPolicy);

        return updatedPolicy;
    }

    @Override
    public void removePolicy(String resource) {
        policyStore.removePolicy(resource);
    }

    @Override
    public void setDefaultPolicy(TrafficPolicy policy) {
        policyStore.setDefaultPolicy(policy);
    }

    @Override
    public TrafficPolicy registerPolicy(PolicyScope scope, TrafficPolicy policy) {
        policyStore.registerPolicy(scope, policy);
        return policy;
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(PolicyScope scope) {
        return policyStore.findPolicy(scope);
    }

    @Override
    public TrafficPolicy updatePolicy(PolicyScope scope, TrafficPolicy policy) {
        TrafficPolicy existingPolicy = policyStore.findPolicy(scope)
                .orElseThrow(() -> new PolicyNotFoundException(scope.toString()));

        TrafficPolicy updatedPolicy = policy.withVersion(existingPolicy.getVersion() + 1);

        policyStore.registerPolicy(scope, updatedPolicy);
        return updatedPolicy;
    }

    @Override
    public TrafficPolicy activatePolicy(PolicyScope scope) {
        return changePolicyStatus(scope, PolicyStatus.ACTIVE);
    }

    @Override
    public TrafficPolicy deactivatePolicy(PolicyScope scope) {
        return changePolicyStatus(scope, PolicyStatus.INACTIVE);
    }

    private TrafficPolicy changePolicyStatus(PolicyScope scope, PolicyStatus status) {
        TrafficPolicy policy = policyStore.findPolicy(scope)
                .orElseThrow(() -> new PolicyNotFoundException(scope.toString()));

        TrafficPolicy updatedPolicy = policy.withStatus(status);
        policyStore.registerPolicy(scope, updatedPolicy);

        return updatedPolicy;
    }

    @Override
    public void removePolicy(PolicyScope scope) {
        policyStore.removePolicy(scope);
    }
}