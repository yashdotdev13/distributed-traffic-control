package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class InMemoryPolicyProvider implements PolicyProvider, PolicyStore {

    private final Map<String, TrafficPolicy> policiesByResource = new ConcurrentHashMap<>();
    private final Map<PolicyMatchKey, TrafficPolicy> policiesBySubjectAndResource = new ConcurrentHashMap<>();
    private final Map<PolicyScope, TrafficPolicy> hierarchicalPolicies =
            new ConcurrentHashMap<>();

    private volatile TrafficPolicy defaultPolicy;

    public InMemoryPolicyProvider() {
    }

    public InMemoryPolicyProvider(TrafficPolicy defaultPolicy) {
        this.defaultPolicy = Objects.requireNonNull(
                defaultPolicy,
                "defaultPolicy must not be null"
        );
    }

    @Override
    public void registerPolicy(String resource, TrafficPolicy policy) {
        validateResource(resource);
        Objects.requireNonNull(policy, "policy must not be null");

        policiesByResource.put(resource, policy);
    }

    public void registerPolicy(TrafficSubject subject, String resource, TrafficPolicy policy) {
        Objects.requireNonNull(subject, "subject must not be null");
        validateResource(resource);
        Objects.requireNonNull(policy, "policy must not be null");

        policiesBySubjectAndResource.put(
                new PolicyMatchKey(subject, resource),
                policy
        );
    }

    public Optional<TrafficPolicy> findPolicy(String resource) {
        validateResource(resource);

        return Optional.ofNullable(policiesByResource.get(resource));
    }

    @Override
    public List<PolicyRegistration> findAllPolicies() {
        return policiesByResource.entrySet()
                .stream()
                .map(entry -> new PolicyRegistration(entry.getKey(), entry.getValue()))
                .toList();
    }

    @Override
    public void removePolicy(String resource) {
        validateResource(resource);

        policiesByResource.remove(resource);
    }

    public void removePolicy(TrafficSubject subject, String resource) {
        Objects.requireNonNull(subject, "subject must not be null");
        validateResource(resource);

        policiesBySubjectAndResource.remove(new PolicyMatchKey(subject, resource));
    }

    @Override
    public void setDefaultPolicy(TrafficPolicy policy) {
        this.defaultPolicy = Objects.requireNonNull(
                policy,
                "policy must not be null"
        );
    }

    @Override
    public Optional<TrafficPolicy> findDefaultPolicy() {
        return Optional.ofNullable(defaultPolicy);
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        TrafficPolicy subjectPolicy = policiesBySubjectAndResource.get(
                new PolicyMatchKey(request.getSubject(), request.getResource())
        );

        if (subjectPolicy != null) {
            return Optional.of(subjectPolicy);
        }

        TrafficPolicy resourcePolicy = policiesByResource.get(request.getResource());

        if (resourcePolicy != null) {
            return Optional.of(resourcePolicy);
        }

        return Optional.ofNullable(defaultPolicy);
    }

    @Override
    public void registerPolicy(PolicyScope scope, TrafficPolicy policy) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        validateSupportedScope(scope);

        hierarchicalPolicies.put(scope, policy);
    }

    @Override
    public boolean updatePolicyIfVersionMatches(
            String resource,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy) {

        validateResource(resource);
        Objects.requireNonNull(expectedPolicy, "expectedPolicy must not be null");
        Objects.requireNonNull(updatedPolicy, "updatedPolicy must not be null");

        AtomicBoolean updated = new AtomicBoolean(false);

        policiesByResource.compute(resource, (key, currentPolicy) -> {
            if (currentPolicy == expectedPolicy) {
                updated.set(true);
                return updatedPolicy;
            }

            return currentPolicy;
        });

        return updated.get();
    }

    @Override
    public boolean updatePolicyIfVersionMatches(
            PolicyScope scope,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy) {

        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(expectedPolicy, "expectedPolicy must not be null");
        Objects.requireNonNull(updatedPolicy, "updatedPolicy must not be null");

        validateSupportedScope(scope);

        AtomicBoolean updated = new AtomicBoolean(false);

        hierarchicalPolicies.compute(scope, (key, currentPolicy) -> {
            if (currentPolicy == expectedPolicy) {
                updated.set(true);
                return updatedPolicy;
            }

            return currentPolicy;
        });

        return updated.get();
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(PolicyScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");

        validateSupportedScope(scope);

        return Optional.ofNullable(hierarchicalPolicies.get(scope));
    }

    @Override
    public void removePolicy(PolicyScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");

        validateSupportedScope(scope);

        hierarchicalPolicies.remove(scope);
    }

    @Override
    public List<TrafficPolicy> findPolicies(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        List<TrafficPolicy> matchingPolicies = new ArrayList<>();

        // 1. Legacy subject-resource policy (highest precedence)
        TrafficPolicy subjectPolicy = policiesBySubjectAndResource.get(
                new PolicyMatchKey(request.getSubject(), request.getResource()));
        if (subjectPolicy != null) {
            matchingPolicies.add(subjectPolicy);
        }

        // 2. Hierarchical resource policy
        findPolicy(PolicyScope.resource(request.getResource()))
                .ifPresent(matchingPolicies::add);

        // 3. Legacy resource policy
        TrafficPolicy resourcePolicy = policiesByResource.get(request.getResource());
        if (resourcePolicy != null) {
            matchingPolicies.add(resourcePolicy);
        }

        // 4. User policy
        if (request.getSubject().getType() == TrafficSubjectType.USER) {
            findPolicy(PolicyScope.user(request.getSubject().getSubjectId()))
                    .ifPresent(matchingPolicies::add);
        }

        // 5. Tenant policy
        if (request.getTenantId() != null) {
            findPolicy(PolicyScope.tenant(request.getTenantId()))
                    .ifPresent(matchingPolicies::add);
        }

        // 6. Global policy (lowest precedence)
        findPolicy(PolicyScope.global()).ifPresent(matchingPolicies::add);

        // Default policy is used only when no other policy matches.
        if (matchingPolicies.isEmpty() && defaultPolicy != null) {
            matchingPolicies.add(defaultPolicy);
        }

        return List.copyOf(matchingPolicies);
    }

    private void validateSupportedScope(PolicyScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");
    }

    private void validateResource(String resource) {
        if (resource == null || resource.isBlank()) {
            throw new IllegalArgumentException("resource must not be null or blank");
        }
    }
}