package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.policy.PolicyNotFoundException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
class DefaultPolicyManagementServiceTest {

    private static final Instant CREATED_AT = Instant.parse("2026-09-03T00:00:00Z");

    @Test
    void shouldRegisterPolicy() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        TrafficPolicy policy = createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET);
        TrafficPolicy result = service.registerPolicy("/api/orders", policy);
        assertSame(policy, result);
        TrafficRequest request = createRequest("/api/orders");
        assertSame(policy, provider.findPolicy(request).orElseThrow());
    }

    @Test
    void shouldRemovePolicy() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        TrafficPolicy policy = createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET);
        service.registerPolicy("/api/orders", policy);
        service.removePolicy("/api/orders");
        TrafficRequest request = createRequest("/api/orders");
        assertTrue(provider.findPolicy(request).isEmpty());
    }

    @Test
    void shouldSetDefaultPolicy() {

        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        TrafficPolicy policy = createPolicy("default-policy", TrafficPolicyType.FIXED_WINDOW);
        service.setDefaultPolicy(policy);
        TrafficRequest request = createRequest("/api/products");
        assertSame(policy, provider.findPolicy(request).orElseThrow());
    }

    private TrafficPolicy createPolicy(String policyId, TrafficPolicyType type) {
        return new TrafficPolicy(policyId, policyId, type, PolicyStatus.ACTIVE, 10, 2, Duration.ofMinutes(1), CREATED_AT);
    }

    private TrafficRequest createRequest(String resource) {
        return new TrafficRequest("request-1", new com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject("user-123", com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType.USER), resource, CREATED_AT);
    }


    @Test
    void shouldActivateInactivePolicyAndPreserveItsFields() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        TrafficPolicy original = new TrafficPolicy(
                "orders-policy", "Orders", TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.INACTIVE, 10, 2, Duration.ofMinutes(1), CREATED_AT
        );
        service.registerPolicy("/api/orders", original);

        TrafficPolicy result = service.activatePolicy("/api/orders");

        assertEquals(PolicyStatus.ACTIVE, result.getStatus());
        assertEquals(original.getPolicyId(), result.getPolicyId());
        assertEquals(original.getName(), result.getName());
        assertEquals(original.getType(), result.getType());
        assertEquals(original.getCapacity(), result.getCapacity());
        assertEquals(original.getRefillRate(), result.getRefillRate());
        assertEquals(original.getWindowDuration(), result.getWindowDuration());
        assertEquals(original.getCreatedAt(), result.getCreatedAt());
        assertEquals(2L, result.getVersion());
        assertSame(result, provider.findPolicy("/api/orders").orElseThrow());
    }

    @Test
    void shouldDeactivateActivePolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        service.registerPolicy("/api/orders",
                createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET));

        TrafficPolicy result = service.deactivatePolicy("/api/orders");

        assertEquals(PolicyStatus.INACTIVE, result.getStatus());
        assertEquals(PolicyStatus.INACTIVE,
                provider.findPolicy("/api/orders").orElseThrow().getStatus());
        assertEquals(2L, result.getVersion());
    }

    @Test
    void activatingAnAlreadyActivePolicyShouldBeIdempotent() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        service.registerPolicy("/api/orders",
                createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET));

        TrafficPolicy first = service.activatePolicy("/api/orders");
        TrafficPolicy second = service.activatePolicy("/api/orders");

        assertEquals(PolicyStatus.ACTIVE, second.getStatus());
        assertEquals(first.getPolicyId(), second.getPolicyId());
        assertEquals(first.getCreatedAt(), second.getCreatedAt());
        assertEquals(1L, first.getVersion());
        assertEquals(1L, second.getVersion());
    }

    @Test
    void deactivatingAnAlreadyInactivePolicyShouldBeIdempotent() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);
        service.registerPolicy("/api/orders",
                createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET));

        service.deactivatePolicy("/api/orders");
        TrafficPolicy second = service.deactivatePolicy("/api/orders");

        assertEquals(PolicyStatus.INACTIVE, second.getStatus());
        assertEquals(2L, second.getVersion());
    }

    @Test
    void changingStatusOfMissingPolicyShouldThrowException() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        assertThrows(PolicyNotFoundException.class,
                () -> service.activatePolicy("/api/missing"));
        assertThrows(PolicyNotFoundException.class,
                () -> service.deactivatePolicy("/api/missing"));
    }

    @Test
    void shouldRegisterAndFindScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        PolicyScope scope = PolicyScope.tenant("tenant-123");
        TrafficPolicy policy = createPolicy("tenant-policy", TrafficPolicyType.TOKEN_BUCKET);

        TrafficPolicy result = service.registerPolicy(scope, policy);

        assertSame(policy, result);
        assertSame(policy, service.findPolicy(scope).orElseThrow());
    }

    @Test
    void shouldUpdateExistingScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        PolicyScope scope = PolicyScope.user("user-123");

        service.registerPolicy(scope,
                createPolicy("user-policy", TrafficPolicyType.TOKEN_BUCKET));

        TrafficPolicy updated = new TrafficPolicy(
                "user-policy", "Updated User Policy",
                TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE,
                100, 20, Duration.ofMinutes(1), CREATED_AT
        );

        TrafficPolicy result = service.updatePolicy(scope, updated);

        assertEquals("Updated User Policy", result.getName());
        assertEquals(100, service.findPolicy(scope).orElseThrow().getCapacity());
        assertEquals(2L, result.getVersion());
    }

    @Test
    void shouldThrowExceptionWhenUpdatingMissingScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        PolicyScope scope = PolicyScope.tenant("missing-tenant");

        assertThrows(
                PolicyNotFoundException.class,
                () -> service.updatePolicy(
                        scope,
                        createPolicy("missing-policy", TrafficPolicyType.TOKEN_BUCKET)
                )
        );
    }

    @Test
    void shouldActivateAndDeactivateScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        PolicyScope scope = PolicyScope.resource("/api/orders");

        service.registerPolicy(scope,
                createPolicy("resource-policy", TrafficPolicyType.TOKEN_BUCKET));

        TrafficPolicy deactivated = service.deactivatePolicy(scope);
        assertEquals(PolicyStatus.INACTIVE, deactivated.getStatus());

        TrafficPolicy activated = service.activatePolicy(scope);
        assertEquals(PolicyStatus.ACTIVE, activated.getStatus());
    }

    @Test
    void shouldThrowExceptionWhenActivatingMissingScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        assertThrows(
                PolicyNotFoundException.class,
                () -> service.activatePolicy(PolicyScope.tenant("missing-tenant"))
        );
    }

    @Test
    void shouldRemoveScopedPolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        PolicyScope scope = PolicyScope.global();

        service.registerPolicy(scope,
                createPolicy("global-policy", TrafficPolicyType.TOKEN_BUCKET));

        service.removePolicy(scope);

        assertTrue(service.findPolicy(scope).isEmpty());
    }


    @Test
    void shouldIncrementVersionWhenUpdatingExistingResourcePolicy() {
        InMemoryPolicyProvider provider = new InMemoryPolicyProvider();
        DefaultPolicyManagementService service = new DefaultPolicyManagementService(provider);

        service.registerPolicy(
                "/api/orders",
                createPolicy("orders-policy", TrafficPolicyType.TOKEN_BUCKET)
        );

        TrafficPolicy updated = new TrafficPolicy(
                "orders-policy",
                "Updated Orders Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                20,
                Duration.ofMinutes(1),
                CREATED_AT
        );

        TrafficPolicy result = service.updatePolicy("/api/orders", updated);

        assertEquals(2L, result.getVersion());
        assertEquals(2L, service.findPolicy("/api/orders").orElseThrow().getVersion());
        assertEquals(100L, result.getCapacity());
    }

}