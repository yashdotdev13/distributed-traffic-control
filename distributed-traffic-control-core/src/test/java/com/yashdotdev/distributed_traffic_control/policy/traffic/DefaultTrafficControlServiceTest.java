package com.yashdotdev.distributed_traffic_control.policy.traffic;

import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import com.yashdotdev.distributed_traffic_control.lease.LeaseConsumptionResult;
import com.yashdotdev.distributed_traffic_control.lease.QuotaLease;
import com.yashdotdev.distributed_traffic_control.policy.*;
import com.yashdotdev.distributed_traffic_control.quota.InMemoryQuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaConsumptionResult;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.traffic.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultTrafficControlServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-30T10:00:00Z");

    private TrafficRequest request() {
        return new TrafficRequest(
                "request-1",
                new TrafficSubject("user-123", TrafficSubjectType.USER),
                "/api/orders",
                NOW
        );
    }

    private TrafficPolicy policy(
            String id,
            PolicyStatus status,
            long capacity) {

        return new TrafficPolicy(
                id,
                id,
                TrafficPolicyType.FIXED_WINDOW,
                status,
                capacity,
                1,
                Duration.ofMinutes(1),
                NOW
        );
    }

    private CapacityAllocator noOpAllocator() {
        CapacityAllocator allocator = mock(CapacityAllocator.class);
        when(allocator.allocate(any(), any()))
                .thenReturn(Optional.empty());
        return allocator;
    }

    @Test
    void shouldAllowRequestWhenQuotaIsAvailable() {
        TrafficPolicy policy =
                policy("orders-policy", PolicyStatus.ACTIVE, 10);

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(policy),
                        new InMemoryQuotaCoordinator(),
                        noOpAllocator()
                );

        assertTrue(service.evaluate(request()).isAllowed());
    }

    @Test
    void shouldRejectWhenNoPolicyExists() {
        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(),
                        mock(InMemoryQuotaCoordinator.class),
                        noOpAllocator()
                );

        TrafficDecision decision = service.evaluate(request());

        assertFalse(decision.isAllowed());
        assertEquals("No traffic policy found", decision.getReason());
    }

    @Test
    void shouldRejectWhenPolicyIsInactive() {
        TrafficPolicy policy =
                policy("orders-policy", PolicyStatus.INACTIVE, 10);

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(policy),
                        mock(InMemoryQuotaCoordinator.class),
                        noOpAllocator()
                );

        TrafficDecision decision = service.evaluate(request());

        assertFalse(decision.isAllowed());
        assertEquals("Traffic policy is inactive", decision.getReason());
    }

    @Test
    void shouldRejectNullRequest() {
        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(),
                        mock(InMemoryQuotaCoordinator.class),
                        noOpAllocator()
                );

        assertThrows(
                NullPointerException.class,
                () -> service.evaluate(null)
        );
    }

    @Test
    void shouldRejectWhenQuotaIsExhaustedAndNoLeaseIsAvailable() {
        TrafficPolicy policy =
                policy("orders-policy", PolicyStatus.ACTIVE, 10);

        QuotaCoordinator quotaCoordinator = mock(QuotaCoordinator.class);

        when(quotaCoordinator.tryConsume(any(), any()))
                .thenReturn(new QuotaConsumptionResult(false, 0));

        CapacityAllocator allocator = noOpAllocator();

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(policy),
                        quotaCoordinator,
                        allocator
                );

        TrafficDecision decision = service.evaluate(request());

        assertFalse(decision.isAllowed());
        assertEquals("Traffic quota exhausted", decision.getReason());
    }

    @Test
    void shouldAllowRequestWhenLeaseConsumptionSucceeds() {
        TrafficPolicy policy =
                policy("orders-policy", PolicyStatus.ACTIVE, 10);

        QuotaCoordinator quotaCoordinator = mock(QuotaCoordinator.class);

        when(quotaCoordinator.tryConsume(any(), any()))
                .thenReturn(new QuotaConsumptionResult(false, 0));

        CapacityAllocator allocator = mock(CapacityAllocator.class);
        QuotaLease lease = mock(QuotaLease.class);

        when(allocator.allocate(any(), any()))
                .thenReturn(Optional.of(lease));

        when(allocator.tryConsume(lease, NOW))
                .thenReturn(new LeaseConsumptionResult(true, 5));

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(policy),
                        quotaCoordinator,
                        allocator
                );

        TrafficDecision decision = service.evaluate(request());

        assertTrue(decision.isAllowed());
        assertEquals(5, decision.getRemainingCapacity());
    }

    @Test
    void shouldRejectWhenLeaseConsumptionFails() {
        TrafficPolicy policy =
                policy("orders-policy", PolicyStatus.ACTIVE, 10);

        QuotaCoordinator quotaCoordinator = mock(QuotaCoordinator.class);

        when(quotaCoordinator.tryConsume(any(), any()))
                .thenReturn(new QuotaConsumptionResult(false, 0));

        CapacityAllocator allocator = mock(CapacityAllocator.class);
        QuotaLease lease = mock(QuotaLease.class);

        when(allocator.allocate(any(), any()))
                .thenReturn(Optional.of(lease));

        when(allocator.tryConsume(lease, NOW))
                .thenReturn(new LeaseConsumptionResult(false, 0));

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        new InMemoryPolicyProvider(policy),
                        quotaCoordinator,
                        allocator
                );

        TrafficDecision decision = service.evaluate(request());

        assertFalse(decision.isAllowed());
        assertEquals("Traffic quota exhausted", decision.getReason());
    }

    @Test
    void shouldEvaluateAllPoliciesAndReturnMinimumRemainingCapacity() {
        TrafficPolicy firstPolicy =
                policy("user-policy", PolicyStatus.ACTIVE, 10);

        TrafficPolicy secondPolicy =
                policy("global-policy", PolicyStatus.ACTIVE, 20);

        PolicyProvider policyProvider = mock(PolicyProvider.class);

        when(policyProvider.findPolicies(any(TrafficRequest.class)))
                .thenReturn(List.of(firstPolicy, secondPolicy));

        QuotaCoordinator quotaCoordinator = mock(QuotaCoordinator.class);

        when(quotaCoordinator.tryConsume(any(), any()))
                .thenReturn(
                        new QuotaConsumptionResult(true, 7),
                        new QuotaConsumptionResult(true, 3)
                );

        DefaultTrafficControlService service =
                new DefaultTrafficControlService(
                        policyProvider,
                        quotaCoordinator,
                        noOpAllocator()
                );

        TrafficDecision decision = service.evaluate(request());

        assertTrue(decision.isAllowed());
        assertEquals(3, decision.getRemainingCapacity());

        verify(quotaCoordinator, times(2)).tryConsume(any(), any());
    }
}
