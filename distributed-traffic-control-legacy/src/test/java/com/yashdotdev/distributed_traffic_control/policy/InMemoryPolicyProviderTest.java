package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryPolicyProviderTest {

    private static final Instant CREATED_AT = Instant.parse("2026-09-03T00:00:00Z");

    @Test
    void shouldReturnRegisteredPolicyForMatchingResource() {

        TrafficPolicy defaultPolicy = createPolicy("default-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy ordersPolicy = createPolicy("orders-policy", TrafficPolicyType.FIXED_WINDOW);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(defaultPolicy);
        provider.registerPolicy("/api/orders", ordersPolicy);
        TrafficRequest request = createRequest("/api/orders");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(ordersPolicy, result.get());
    }

    @Test
    void shouldReturnDefaultPolicyWhenResourceHasNoRegisteredPolicy() {

        TrafficPolicy defaultPolicy = createPolicy("default-policy", TrafficPolicyType.TOKEN_BUCKET);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(defaultPolicy);
        TrafficRequest request = createRequest("/api/products");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(defaultPolicy, result.get());
    }

    @Test
    void shouldReturnEmptyWhenNoPolicyIsRegistered() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        TrafficRequest request = createRequest("/api/products");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isEmpty());
    }

    @Test
    void shouldReplaceExistingPolicyForSameResource() {

        TrafficPolicy firstPolicy = createPolicy("first-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy secondPolicy = createPolicy("second-policy", TrafficPolicyType.FIXED_WINDOW);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        provider.registerPolicy("/api/orders", firstPolicy);
        provider.registerPolicy("/api/orders", secondPolicy);
        TrafficRequest request = createRequest("/api/orders");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(secondPolicy, result.get());
    }

    @Test
    void shouldRemoveRegisteredPolicy() {

        TrafficPolicy policy = createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        provider.registerPolicy("/api/orders", policy);
        provider.removePolicy("/api/orders");
        TrafficRequest request = createRequest("/api/orders");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isEmpty());
    }

    @Test
    void shouldReturnNewDefaultPolicyAfterDefaultPolicyIsChanged() {

        TrafficPolicy firstDefaultPolicy = createPolicy("default-policy-1", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy secondDefaultPolicy = createPolicy("default-policy-2", TrafficPolicyType.SLIDING_WINDOW);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(firstDefaultPolicy);
        provider.setDefaultPolicy(secondDefaultPolicy);
        TrafficRequest request = createRequest("/api/products");
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(secondDefaultPolicy, result.get());
    }

    @Test
    void shouldRejectBlankResourceDuringRegistration() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        TrafficPolicy policy = createPolicy("test-policy", TrafficPolicyType.TOKEN_BUCKET);
        assertThrows(IllegalArgumentException.class, () -> provider.registerPolicy("", policy));
    }

    @Test
    void shouldRejectNullPolicyDuringRegistration() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        assertThrows(NullPointerException.class, () -> provider.registerPolicy("/api/orders", null));
    }

    @Test
    void shouldRejectNullRequest() {
        TrafficPolicy defaultPolicy = createPolicy("default-policy", TrafficPolicyType.TOKEN_BUCKET);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(defaultPolicy);
        assertThrows(NullPointerException.class, () -> provider.findPolicy((TrafficRequest) null));
    }

    @Test
    void shouldReturnSubjectSpecificPolicyBeforeResourcePolicy() {

        TrafficPolicy resourcePolicy = createPolicy("resource-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy subjectPolicy = createPolicy("subject-policy", TrafficPolicyType.FIXED_WINDOW);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(resourcePolicy);
        TrafficSubject subject = new TrafficSubject("user-123", TrafficSubjectType.USER);
        provider.registerPolicy(subject, "/api/orders", subjectPolicy);
        TrafficRequest request = new TrafficRequest("request-1", subject, "/api/orders", CREATED_AT);
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(subjectPolicy, result.get());
    }

    @Test
    void shouldFallBackToResourcePolicyForDifferentSubject() {

        TrafficPolicy resourcePolicy = createPolicy("resource-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy subjectPolicy = createPolicy("subject-policy", TrafficPolicyType.FIXED_WINDOW);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        provider.registerPolicy("/api/orders", resourcePolicy);
        provider.registerPolicy(new TrafficSubject("user-123", TrafficSubjectType.USER), "/api/orders", subjectPolicy);
        TrafficRequest request = new TrafficRequest("request-2", new TrafficSubject("user-456", TrafficSubjectType.USER), "/api/orders", CREATED_AT);
        Optional<TrafficPolicy> result = provider.findPolicy(request);
        assertTrue(result.isPresent());
        assertSame(resourcePolicy, result.get());
    }


    @Test
    void shouldRemoveSubjectSpecificPolicy() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        TrafficSubject subject = new TrafficSubject("user-123", TrafficSubjectType.USER);
        TrafficPolicy policy = createPolicy("subject-policy", TrafficPolicyType.TOKEN_BUCKET);
        provider.registerPolicy(subject, "/api/orders", policy);
        provider.removePolicy(subject, "/api/orders");
        TrafficRequest request = new TrafficRequest("request-1", subject, "/api/orders", CREATED_AT);
        assertTrue(provider.findPolicy(request).isEmpty());
    }

    @Test
    void shouldReturnGlobalAndTenantPolicies() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();

        TrafficPolicy globalPolicy = createPolicy("global-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy tenantPolicy = createPolicy("tenant-policy", TrafficPolicyType.FIXED_WINDOW);

        provider.registerPolicy(PolicyScope.global(), globalPolicy);
        provider.registerPolicy(PolicyScope.tenant("tenant-123"), tenantPolicy);

        TrafficRequest request = new TrafficRequest(
                "request-1",
                new TrafficSubject("user-123", TrafficSubjectType.USER),
                "tenant-123",
                "/api/orders",
                CREATED_AT
        );

        List<TrafficPolicy> policies = provider.findPolicies(request);

        assertEquals(2, policies.size());
        assertTrue(policies.contains(globalPolicy));
        assertTrue(policies.contains(tenantPolicy));
    }

    @Test
    void shouldReturnTenantUserAndResourcePolicies() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();

        TrafficPolicy tenantPolicy = createPolicy("tenant-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy userPolicy = createPolicy("user-policy", TrafficPolicyType.FIXED_WINDOW);
        TrafficPolicy resourcePolicy = createPolicy("resource-policy", TrafficPolicyType.SLIDING_WINDOW);

        provider.registerPolicy(PolicyScope.tenant("tenant-123"), tenantPolicy);
        provider.registerPolicy(PolicyScope.user("user-123"), userPolicy);
        provider.registerPolicy(PolicyScope.resource("/api/orders"), resourcePolicy);

        TrafficRequest request = new TrafficRequest(
                "request-2",
                new TrafficSubject("user-123", TrafficSubjectType.USER),
                "tenant-123",
                "/api/orders",
                CREATED_AT
        );

        List<TrafficPolicy> policies = provider.findPolicies(request);

        assertEquals(3, policies.size());
        assertTrue(policies.contains(tenantPolicy));
        assertTrue(policies.contains(userPolicy));
        assertTrue(policies.contains(resourcePolicy));
    }

    @Test
    void shouldUseDefaultPolicyWhenNoScopedPolicyMatches() {
        TrafficPolicy defaultPolicy = createPolicy("default-policy", TrafficPolicyType.TOKEN_BUCKET);
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider(defaultPolicy);

        List<TrafficPolicy> policies = provider.findPolicies(createRequest("/api/products"));

        assertEquals(1, policies.size());
        assertSame(defaultPolicy, policies.get(0));
    }

    @Test
    void shouldReturnEmptyListWhenNoPolicyMatches() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();

        List<TrafficPolicy> policies = provider.findPolicies(createRequest("/api/products"));

        assertTrue(policies.isEmpty());
    }


    @Test
    void shouldReturnPoliciesInPrecedenceOrder() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();

        TrafficSubject subject = new TrafficSubject("user-123", TrafficSubjectType.USER);

        TrafficPolicy subjectResourcePolicy =
                createPolicy("subject-resource", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy hierarchicalResourcePolicy =
                createPolicy("hierarchical-resource", TrafficPolicyType.FIXED_WINDOW);
        TrafficPolicy legacyResourcePolicy =
                createPolicy("legacy-resource", TrafficPolicyType.SLIDING_WINDOW);
        TrafficPolicy userPolicy =
                createPolicy("user-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy tenantPolicy =
                createPolicy("tenant-policy", TrafficPolicyType.FIXED_WINDOW);
        TrafficPolicy globalPolicy =
                createPolicy("global-policy", TrafficPolicyType.SLIDING_WINDOW);

        provider.registerPolicy(subject, "/api/orders", subjectResourcePolicy);
        provider.registerPolicy(PolicyScope.resource("/api/orders"), hierarchicalResourcePolicy);
        provider.registerPolicy("/api/orders", legacyResourcePolicy);
        provider.registerPolicy(PolicyScope.user("user-123"), userPolicy);
        provider.registerPolicy(PolicyScope.tenant("tenant-123"), tenantPolicy);
        provider.registerPolicy(PolicyScope.global(), globalPolicy);

        TrafficRequest request = new TrafficRequest(
                "request-1",
                subject,
                "tenant-123",
                "/api/orders",
                CREATED_AT
        );

        List<TrafficPolicy> policies = provider.findPolicies(request);

        assertEquals(
                List.of(
                        subjectResourcePolicy,
                        hierarchicalResourcePolicy,
                        legacyResourcePolicy,
                        userPolicy,
                        tenantPolicy,
                        globalPolicy
                ),
                policies
        );
    }


    private TrafficPolicy createPolicy(String policyId, TrafficPolicyType type) {
        return new TrafficPolicy(policyId, policyId, type, PolicyStatus.ACTIVE, 10, 2, Duration.ofMinutes(1), CREATED_AT);
    }

    private TrafficRequest createRequest(String resource) {
        TrafficSubject subject = new TrafficSubject("user-123", TrafficSubjectType.USER);

        return new TrafficRequest("request-" + resource, subject, resource, CREATED_AT);
    }
}
