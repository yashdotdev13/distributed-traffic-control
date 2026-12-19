package com.yashdotdev.distributed_traffic_control.allocation;

import com.yashdotdev.distributed_traffic_control.lease.*;
import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryCapacityAllocatorTest {

    @Test
    void shouldAllocateCapacityUsingConfiguredNodeAndLeaseDuration() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationStrategy allocationStrategy = new FixedAllocationStrategy();
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));
        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, allocationStrategy, allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();

        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 40, 10, Instant.parse("2026-08-28T09:00:00Z"));
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = capacityAllocator.allocate(policy, quotaKey);

        assertTrue(lease.isPresent());
        assertEquals("node-1", lease.get().getNodeId());
        assertEquals(40, lease.get().getAllocatedCapacity());
        assertEquals(40, lease.get().getRemainingCapacity());
        assertEquals(Instant.parse("2026-08-28T10:01:00Z"), lease.get().getExpiresAt());
    }

    @Test
    void shouldConsumeCapacityFromAllocatedLease() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationStrategy allocationStrategy = new FixedAllocationStrategy();
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));
        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, allocationStrategy, allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();

        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 40, 10, Instant.parse("2026-08-28T09:00:00Z"));
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(lease.isPresent());
        QuotaLease quotaLease = lease.get();
        assertEquals(40, quotaLease.getRemainingCapacity());
        LeaseConsumptionResult result = leaseCoordinator.tryConsume(quotaLease, "node-1", clock.instant());
        assertTrue(result.isConsumed());
        assertEquals(39, result.getRemainingCapacity());
        assertEquals(39, quotaLease.getRemainingCapacity());
    }

    @Test
    void shouldConsumeCapacityThroughLeaseCoordinator() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationStrategy allocationStrategy = new FixedAllocationStrategy();
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));
        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, allocationStrategy, allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();
        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 40, 10, Instant.parse("2026-08-28T09:00:00Z"));
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(lease.isPresent());
        assertEquals(40, lease.get().getRemainingCapacity());
        LeaseConsumptionResult result = capacityAllocator.tryConsume(lease.get(), clock.instant());
        assertTrue(result.isConsumed());
        assertEquals(39, result.getRemainingCapacity());
        assertEquals(39, lease.get().getRemainingCapacity());
    }

    @Test
    void shouldReuseExistingValidLease() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));
        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, new FixedAllocationStrategy(), allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();
        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 40, 10, Instant.parse("2026-08-28T09:00:00Z"));
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> firstLease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(firstLease.isPresent());
        Optional<QuotaLease> secondLease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(secondLease.isPresent());
        assertSame(firstLease.get(), secondLease.get());
        assertEquals(40, secondLease.get().getAllocatedCapacity());

        assertEquals(40, secondLease.get().getRemainingCapacity());
    }

    @Test
    void shouldAcquireNewLeaseWhenExistingLeaseIsExhausted() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));
        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, new FixedAllocationStrategy(), allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();
        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 2, 10, Instant.parse("2026-08-28T09:00:00Z"));

        /*
         * Four units of global capacity allow two
         * separate leases of two units each.
         */
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> firstLease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(firstLease.isPresent());
        QuotaLease lease = firstLease.get();
        assertEquals(2, lease.getRemainingCapacity());
        LeaseConsumptionResult firstConsumption = capacityAllocator.tryConsume(lease, clock.instant());
        assertTrue(firstConsumption.isConsumed());
        assertEquals(1, firstConsumption.getRemainingCapacity());
        LeaseConsumptionResult secondConsumption = capacityAllocator.tryConsume(lease, clock.instant());
        assertTrue(secondConsumption.isConsumed());
        assertEquals(0, secondConsumption.getRemainingCapacity());
        assertTrue(leaseStore.find(quotaKey).isEmpty());
        Optional<QuotaLease> secondLease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(secondLease.isPresent());
        assertNotSame(firstLease.get(), secondLease.get());
        assertEquals(2, secondLease.get().getAllocatedCapacity());
        assertEquals(2, secondLease.get().getRemainingCapacity());
    }

    @Test
    void shouldAcquireNewLeaseWhenExistingLeaseIsExpired() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:02:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator capacityAllocator = new InMemoryCapacityAllocator(leaseCoordinator, new FixedAllocationStrategy(), allocationProperties, leaseStore, clock);
        QuotaKey quotaKey = createQuotaKey();
        TrafficPolicy policy = new TrafficPolicy("test-policy", "Test Policy", TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE, 2, 10, Instant.parse("2026-08-28T09:00:00Z"));
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        /*
         * Manually create a lease that was issued at 10:00
         * and expired at 10:01.
         */
        QuotaLease expiredLease = new QuotaLease("expired-lease", quotaKey, "node-1", 2, Instant.parse("2026-08-28T10:00:00Z"), Instant.parse("2026-08-28T10:01:00Z"));
        leaseStore.save(expiredLease);

        /*
         * The expired lease is only in the local store.
         * The coordinator does not own this manually-created lease,
         * so allocate() must remove the stale local lease and
         * then acquire a fresh lease from the coordinator.
         */
        Optional<QuotaLease> newLease = capacityAllocator.allocate(policy, quotaKey);
        assertTrue(newLease.isPresent());
        assertNotSame(expiredLease, newLease.get());
        assertEquals(2, newLease.get().getAllocatedCapacity());
        assertEquals(2, newLease.get().getRemainingCapacity());
        assertEquals("node-1", newLease.get().getNodeId());
        assertEquals(Instant.parse("2026-08-28T10:02:00Z"), newLease.get().getIssuedAt());
        assertTrue(leaseStore.find(quotaKey).isPresent());
        assertSame(newLease.get(), leaseStore.find(quotaKey).get());
    }

    @Test
    void shouldRejectConsumptionFromDifferentNode() {

        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);
        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        QuotaLease quotaLease = lease.get();
        assertEquals("node-a", quotaLease.getNodeId());

        /*
         * The owner of the lease should be able to consume it.
         */
        LeaseConsumptionResult ownerResult = leaseCoordinator.tryConsume(quotaLease, "node-a", clock.instant());
        assertTrue(ownerResult.isConsumed());
        assertEquals(19, ownerResult.getRemainingCapacity());

        /*
         * A different node must not be allowed
         * to consume the same lease.
         */
        LeaseConsumptionResult otherNodeResult = leaseCoordinator.tryConsume(quotaLease, "node-b", clock.instant());
        assertFalse(otherNodeResult.isConsumed());
        assertEquals(19, otherNodeResult.getRemainingCapacity());

        /*
         * The unauthorized attempt must not change
         * the remaining capacity.
         */
        assertEquals(19, quotaLease.getRemainingCapacity());
    }


    @Test
    void shouldReleaseAllLeasesOwnedByCurrentNodeDuringShutdown() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                leaseCoordinator,
                new FixedAllocationStrategy(),
                allocationProperties,
                leaseStore,
                clock
        );

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(
                quotaKey.getPolicyId(),
                quotaKey.getResources()
        );

        leaseCoordinator.registerCapacity(capacityKey, 100);

        TrafficPolicy policy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                40,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        Optional<QuotaLease> lease = allocator.allocate(policy, quotaKey);
        assertTrue(lease.isPresent());

        allocator.releaseAll();

        assertTrue(leaseStore.findAll().isEmpty());

        // Released unused capacity should be available again.
        Optional<QuotaLease> reacquiredLease = leaseCoordinator.acquireLease(
                quotaKey,
                "node-2",
                100,
                Duration.ofSeconds(60)
        );

        assertTrue(reacquiredLease.isPresent());
        assertEquals(100, reacquiredLease.get().getAllocatedCapacity());
    }

    @Test
    void shouldNotReleaseLeasesOwnedByAnotherNodeDuringShutdown() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                leaseCoordinator,
                new FixedAllocationStrategy(),
                allocationProperties,
                leaseStore,
                clock
        );

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(
                quotaKey.getPolicyId(),
                quotaKey.getResources()
        );

        leaseCoordinator.registerCapacity(capacityKey, 100);

        QuotaLease foreignLease = leaseCoordinator.acquireLease(
                quotaKey,
                "node-2",
                20,
                Duration.ofSeconds(60)
        ).orElseThrow();

        leaseStore.save(foreignLease);

        allocator.releaseAll();

        // The foreign lease must remain active.
        LeaseConsumptionResult result = leaseCoordinator.tryConsume(
                foreignLease,
                "node-2",
                clock.instant()
        );

        assertTrue(result.isConsumed());
        assertEquals(19, result.getRemainingCapacity());

        // The foreign lease must remain in local storage too.
        assertTrue(leaseStore.find(quotaKey).isPresent());
    }

    @Test
    void shouldMakeShutdownIdempotent() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                leaseCoordinator,
                new FixedAllocationStrategy(),
                allocationProperties,
                leaseStore,
                clock
        );

        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()),
                100
        );

        TrafficPolicy policy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                40,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        assertTrue(allocator.allocate(policy, quotaKey).isPresent());

        allocator.releaseAll();
        allocator.releaseAll();

        assertTrue(leaseStore.findAll().isEmpty());
    }

    @Test
    void shouldRejectAllocationAfterShutdown() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator leaseCoordinator = new InMemoryLeaseCoordinator(clock);
        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                leaseCoordinator,
                new FixedAllocationStrategy(),
                allocationProperties,
                leaseStore,
                clock
        );

        QuotaKey quotaKey = createQuotaKey();

        leaseCoordinator.registerCapacity(
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()),
                100
        );

        TrafficPolicy policy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                40,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        allocator.releaseAll();

        Optional<QuotaLease> lease = allocator.allocate(policy, quotaKey);

        assertTrue(lease.isEmpty());
        assertTrue(leaseStore.findAll().isEmpty());
    }


    @Test
    void shouldContinueReleasingOtherLeasesWhenOneReleaseFails() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator delegate = new InMemoryLeaseCoordinator(clock);

        AllocationProperties properties = new AllocationProperties();
        properties.setNodeId("node-1");
        properties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();

        QuotaKey firstKey = createQuotaKey();
        QuotaKey secondKey = new QuotaKey(
                "test-policy",
                new TrafficSubject("user-456", TrafficSubjectType.USER),
                "/api/payments"
        );

        delegate.registerCapacity(
                new GlobalCapacityKey(firstKey.getPolicyId(), firstKey.getResources()),
                100
        );
        delegate.registerCapacity(
                new GlobalCapacityKey(secondKey.getPolicyId(), secondKey.getResources()),
                100
        );

        QuotaLease firstLease = delegate.acquireLease(
                firstKey, "node-1", 20, Duration.ofSeconds(60)
        ).orElseThrow();

        QuotaLease secondLease = delegate.acquireLease(
                secondKey, "node-1", 20, Duration.ofSeconds(60)
        ).orElseThrow();

        leaseStore.save(firstLease);
        leaseStore.save(secondLease);

        AtomicInteger releaseAttempts = new AtomicInteger();

        LeaseCoordinator failingCoordinator = new LeaseCoordinator() {
            @Override
            public void registerCapacity(GlobalCapacityKey key, long capacity) {
                delegate.registerCapacity(key, capacity);
            }

            @Override
            public boolean removeCapacity(GlobalCapacityKey key) {
                return delegate.removeCapacity(key);
            }

            @Override
            public Optional<QuotaLease> acquireLease(
                    QuotaKey key, String nodeId, long capacity, Duration duration) {
                return delegate.acquireLease(key, nodeId, capacity, duration);
            }

            @Override
            public int recoverExpiredLeases(GlobalCapacityKey key) {
                return delegate.recoverExpiredLeases(key);
            }

            @Override
            public LeaseConsumptionResult tryConsume(
                    QuotaLease lease, String nodeId, Instant time) {
                return delegate.tryConsume(lease, nodeId, time);
            }

            @Override
            public boolean renewLease(
                    QuotaLease lease, String nodeId, Duration extension) {
                return delegate.renewLease(lease, nodeId, extension);
            }

            @Override
            public boolean releaseLease(QuotaLease lease) {
                releaseAttempts.incrementAndGet();

                if (lease.getLeaseId().equals(firstLease.getLeaseId())) {
                    throw new IllegalStateException("Simulated Redis failure");
                }

                return delegate.releaseLease(lease);
            }
        };

        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                failingCoordinator,
                new FixedAllocationStrategy(),
                properties,
                leaseStore,
                clock
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                allocator::releaseAll
        );

        assertEquals(1, exception.getSuppressed().length);
        assertEquals(2, releaseAttempts.get());

        // First lease failed and remains tracked.
        assertTrue(leaseStore.find(firstKey).isPresent());

        // Second lease was successfully released and removed.
        assertTrue(leaseStore.find(secondKey).isEmpty());

        // Shutdown is still active; another releaseAll does not retry.
        allocator.releaseAll();
        assertEquals(2, releaseAttempts.get());
    }

    @Test
    void shouldTreatFalseReleaseResultAsFailureAndContinueCleanup() {
        Clock clock = Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC);

        InMemoryLeaseCoordinator delegate = new InMemoryLeaseCoordinator(clock);

        AllocationProperties properties = new AllocationProperties();
        properties.setNodeId("node-1");
        properties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();

        QuotaKey firstKey = createQuotaKey();
        QuotaKey secondKey = new QuotaKey(
                "test-policy",
                new TrafficSubject("user-456", TrafficSubjectType.USER),
                "/api/payments"
        );

        delegate.registerCapacity(
                new GlobalCapacityKey(firstKey.getPolicyId(), firstKey.getResources()),
                100
        );
        delegate.registerCapacity(
                new GlobalCapacityKey(secondKey.getPolicyId(), secondKey.getResources()),
                100
        );

        QuotaLease firstLease = delegate.acquireLease(
                firstKey, "node-1", 20, Duration.ofSeconds(60)
        ).orElseThrow();

        QuotaLease secondLease = delegate.acquireLease(
                secondKey, "node-1", 20, Duration.ofSeconds(60)
        ).orElseThrow();

        leaseStore.save(firstLease);
        leaseStore.save(secondLease);

        AtomicInteger releaseAttempts = new AtomicInteger();

        LeaseCoordinator coordinator = new LeaseCoordinator() {
            @Override
            public void registerCapacity(GlobalCapacityKey key, long capacity) {
                delegate.registerCapacity(key, capacity);
            }

            @Override
            public boolean removeCapacity(GlobalCapacityKey key) {
                return delegate.removeCapacity(key);
            }

            @Override
            public Optional<QuotaLease> acquireLease(
                    QuotaKey key, String nodeId, long capacity, Duration duration) {
                return delegate.acquireLease(key, nodeId, capacity, duration);
            }

            @Override
            public int recoverExpiredLeases(GlobalCapacityKey key) {
                return delegate.recoverExpiredLeases(key);
            }

            @Override
            public LeaseConsumptionResult tryConsume(
                    QuotaLease lease, String nodeId, Instant time) {
                return delegate.tryConsume(lease, nodeId, time);
            }

            @Override
            public boolean renewLease(
                    QuotaLease lease, String nodeId, Duration extension) {
                return delegate.renewLease(lease, nodeId, extension);
            }

            @Override
            public boolean releaseLease(QuotaLease lease) {
                releaseAttempts.incrementAndGet();

                if (lease.getLeaseId().equals(firstLease.getLeaseId())) {
                    return false;
                }

                return delegate.releaseLease(lease);
            }
        };

        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                coordinator,
                new FixedAllocationStrategy(),
                properties,
                leaseStore,
                clock
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                allocator::releaseAll
        );

        assertEquals(1, exception.getSuppressed().length);
        assertTrue(
                exception.getSuppressed()[0].getMessage().contains(firstLease.getLeaseId())
        );
        assertEquals(2, releaseAttempts.get());

        // Failed release remains tracked.
        assertTrue(leaseStore.find(firstKey).isPresent());

        // Successful release is removed.
        assertTrue(leaseStore.find(secondKey).isEmpty());
    }


    @Test
    void shouldAcquireNewLeaseWhenPolicyCapacityChanges() {

        Clock clock = Clock.fixed(
                Instant.parse("2026-08-28T10:00:00Z"),
                ZoneOffset.UTC
        );

        InMemoryLeaseCoordinator leaseCoordinator =
                new InMemoryLeaseCoordinator(clock);

        AllocationProperties allocationProperties = new AllocationProperties();
        allocationProperties.setNodeId("node-1");
        allocationProperties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();

        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                leaseCoordinator,
                new FixedAllocationStrategy(),
                allocationProperties,
                leaseStore,
                clock
        );

        QuotaKey quotaKey = createQuotaKey();

        leaseCoordinator.registerCapacity(
                new GlobalCapacityKey(
                        quotaKey.getPolicyId(),
                        quotaKey.getResources()
                ),
                100
        );

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                40,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                60,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        QuotaLease originalLease =
                allocator.allocate(originalPolicy, quotaKey).orElseThrow();

        assertEquals(40, originalLease.getAllocatedCapacity());

        QuotaLease updatedLease =
                allocator.allocate(updatedPolicy, quotaKey).orElseThrow();

        assertNotSame(originalLease, updatedLease);
        assertEquals(60, updatedLease.getAllocatedCapacity());
        assertEquals(60, updatedLease.getRemainingCapacity());

        assertSame(updatedLease, leaseStore.find(quotaKey).orElseThrow());

        // The original lease must no longer be consumable.
        LeaseConsumptionResult oldLeaseResult =
                leaseCoordinator.tryConsume(
                        originalLease,
                        "node-1",
                        clock.instant()
                );

        assertFalse(oldLeaseResult.isConsumed());
    }

    @Test
    void shouldNotAcquireReplacementWhenExistingLeaseReleaseFails() {

        Clock clock = Clock.fixed(
                Instant.parse("2026-08-28T10:00:00Z"),
                ZoneOffset.UTC
        );

        InMemoryLeaseCoordinator delegate = new InMemoryLeaseCoordinator(clock);

        AllocationProperties properties = new AllocationProperties();
        properties.setNodeId("node-1");
        properties.setLeaseDuration(Duration.ofSeconds(60));

        InMemoryLeaseStore leaseStore = new InMemoryLeaseStore();
        QuotaKey quotaKey = createQuotaKey();

        delegate.registerCapacity(
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()),
                100
        );

        QuotaLease existingLease = delegate.acquireLease(
                quotaKey,
                "node-1",
                40,
                Duration.ofSeconds(60)
        ).orElseThrow();

        leaseStore.save(existingLease);

        AtomicInteger acquisitionAttempts = new AtomicInteger();

        LeaseCoordinator failingCoordinator = new LeaseCoordinator() {

            @Override
            public void registerCapacity(GlobalCapacityKey key, long capacity) {
                delegate.registerCapacity(key, capacity);
            }

            @Override
            public boolean removeCapacity(GlobalCapacityKey key) {
                return delegate.removeCapacity(key);
            }

            @Override
            public Optional<QuotaLease> acquireLease(
                    QuotaKey key, String nodeId, long capacity, Duration duration) {
                acquisitionAttempts.incrementAndGet();
                return delegate.acquireLease(key, nodeId, capacity, duration);
            }

            @Override
            public int recoverExpiredLeases(GlobalCapacityKey key) {
                return delegate.recoverExpiredLeases(key);
            }
            @Override
            public LeaseConsumptionResult tryConsume(
                    QuotaLease lease, String nodeId, Instant time) {
                return delegate.tryConsume(lease, nodeId, time);
            }

            @Override
            public boolean renewLease(
                    QuotaLease lease, String nodeId, Duration extension) {
                return delegate.renewLease(lease, nodeId, extension);
            }

            @Override
            public boolean releaseLease(QuotaLease lease) {
                return false;
            }
        };

        InMemoryCapacityAllocator allocator = new InMemoryCapacityAllocator(
                failingCoordinator,
                new FixedAllocationStrategy(),
                properties,
                leaseStore,
                clock
        );

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "test-policy",
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                60,
                10,
                Instant.parse("2026-08-28T09:00:00Z")
        );

        Optional<QuotaLease> result = allocator.allocate(updatedPolicy, quotaKey);

        assertTrue(result.isEmpty());
        assertSame(existingLease, leaseStore.find(quotaKey).orElseThrow());
        assertEquals(0, acquisitionAttempts.get());
    }

    private QuotaKey createQuotaKey() {
        return new QuotaKey("test-policy", new TrafficSubject("user-123", TrafficSubjectType.USER), "/api/orders");
    }
}