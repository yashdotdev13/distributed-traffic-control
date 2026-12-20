package com.yashdotdev.distributed_traffic_control.policy;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class DefaultPolicyManagementService implements PolicyManagementService {

    private final PolicyStore policyStore;
    private final PolicyChangePublisher policyChangePublisher;

    public DefaultPolicyManagementService(PolicyStore policyStore) {
        this(policyStore, event -> {
            // No-op publisher for existing unit tests.
        });
    }

    public DefaultPolicyManagementService(
            PolicyStore policyStore,
            PolicyChangePublisher policyChangePublisher
    ) {
        this.policyStore = Objects.requireNonNull(policyStore);
        this.policyChangePublisher = Objects.requireNonNull(policyChangePublisher);
    }

    @Override
    public TrafficPolicy registerPolicy(String resource, TrafficPolicy policy) {
        policyStore.registerPolicy(resource, policy);

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.CREATED,
                        null,
                        resource,
                        policy.getPolicyId(),
                        policy.getVersion(),
                        Instant.now()
                )
        );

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
                .orElseThrow(() -> new PolicyNotFoundException(resource));

        TrafficPolicy updatedPolicy = policy.withVersion(existingPolicy.getVersion() + 1);

        boolean updated = policyStore.updatePolicyIfVersionMatches(
                resource,
                existingPolicy,
                updatedPolicy
        );

        if (!updated) {
            throw new PolicyVersionConflictException(
                    "Policy was modified concurrently for resource: " + resource
            );
        }

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.UPDATED,
                        null,
                        resource,
                        updatedPolicy.getPolicyId(),
                        updatedPolicy.getVersion(),
                        Instant.now()
                )
        );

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

        if (policy.getStatus() == status) {
            return policy;
        }

        boolean updated = policyStore.updatePolicyIfVersionMatches(
                resource,
                policy,
                updatedPolicy
        );

        if (!updated) {
            throw new PolicyVersionConflictException(
                    "Policy was modified concurrently for resource: " + resource
            );
        }

        PolicyChangeType changeType = status == PolicyStatus.ACTIVE
                ? PolicyChangeType.ACTIVATED
                : PolicyChangeType.DEACTIVATED;

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        changeType,
                        null,
                        resource,
                        updatedPolicy.getPolicyId(),
                        updatedPolicy.getVersion(),
                        Instant.now()
                )
        );

        return updatedPolicy;
    }

    @Override
    public void removePolicy(String resource) {
        TrafficPolicy existingPolicy = policyStore.findPolicy(resource)
                .orElseThrow(() -> new PolicyNotFoundException(resource));

        policyStore.removePolicy(resource);

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.DELETED,
                        null,
                        resource,
                        existingPolicy.getPolicyId(),
                        existingPolicy.getVersion(),
                        Instant.now()
                )
        );
    }

    @Override
    public void setDefaultPolicy(TrafficPolicy policy) {
        policyStore.setDefaultPolicy(policy);

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.DEFAULT_UPDATED,
                        null,
                        null,
                        policy.getPolicyId(),
                        policy.getVersion(),
                        Instant.now()
                )
        );
    }

    @Override
    public TrafficPolicy registerPolicy(PolicyScope scope, TrafficPolicy policy) {
        policyStore.registerPolicy(scope, policy);

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.CREATED,
                        scope,
                        null,
                        policy.getPolicyId(),
                        policy.getVersion(),
                        Instant.now()
                )
        );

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

        boolean updated = policyStore.updatePolicyIfVersionMatches(
                scope,
                existingPolicy,
                updatedPolicy
        );

        if (!updated) {
            throw new PolicyVersionConflictException(
                    "Policy was modified concurrently for scope: " + scope
            );
        }

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.UPDATED,
                        scope,
                        null,
                        updatedPolicy.getPolicyId(),
                        updatedPolicy.getVersion(),
                        Instant.now()
                )
        );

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

        if (policy.getStatus() == status) {
            return policy;
        }

        boolean updated = policyStore.updatePolicyIfVersionMatches(
                scope,
                policy,
                updatedPolicy
        );

        if (!updated) {
            throw new PolicyVersionConflictException(
                    "Policy was modified concurrently for scope: " + scope
            );
        }

        PolicyChangeType changeType = status == PolicyStatus.ACTIVE
                ? PolicyChangeType.ACTIVATED
                : PolicyChangeType.DEACTIVATED;

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        changeType,
                        scope,
                        null,
                        updatedPolicy.getPolicyId(),
                        updatedPolicy.getVersion(),
                        Instant.now()
                )
        );

        return updatedPolicy;
    }

    @Override
    public void removePolicy(PolicyScope scope) {
        TrafficPolicy existingPolicy = policyStore.findPolicy(scope)
                .orElseThrow(() -> new PolicyNotFoundException(scope.toString()));

        policyStore.removePolicy(scope);

        policyChangePublisher.publish(
                new PolicyChangeEvent(
                        PolicyChangeType.DELETED,
                        scope,
                        null,
                        existingPolicy.getPolicyId(),
                        existingPolicy.getVersion(),
                        Instant.now()
                )
        );
    }
}