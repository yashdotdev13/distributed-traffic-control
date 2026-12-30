package com.yashdotdev.distributed_traffic_control.allocation;

import com.yashdotdev.distributed_traffic_control.lease.LeaseConsumptionResult;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.LeaseStore;
import com.yashdotdev.distributed_traffic_control.lease.QuotaLease;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class InMemoryCapacityAllocator implements CapacityAllocator {

    private final LeaseCoordinator leaseCoordinator;
    private final AllocationStrategy allocationStrategy;
    private final String nodeId;
    private final Duration leaseDuration;
    private final LeaseStore leaseStore;
    private final Clock clock;

    private final Object lifecycleLock = new Object();

    private boolean shuttingDown;

    public InMemoryCapacityAllocator(
            LeaseCoordinator leaseCoordinator,
            AllocationStrategy allocationStrategy,
            String nodeId,
            Duration leaseDuration,
            LeaseStore leaseStore,
            Clock clock) {
        this.leaseCoordinator = leaseCoordinator;
        this.allocationStrategy = allocationStrategy;
        this.nodeId = nodeId;
        this.leaseDuration = leaseDuration;
        this.leaseStore = leaseStore;
        this.clock = clock;
    }

    @Override
    public Optional<QuotaLease> allocate(TrafficPolicy policy, QuotaKey quotaKey) {
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return Optional.empty();
            }

            Instant currentTime = clock.instant();
            long allocationCapacity = allocationStrategy.determineCapacity(policy);
            Optional<QuotaLease> existingLease = leaseStore.find(quotaKey);

            if (existingLease.isPresent()) {
                QuotaLease lease = existingLease.get();

                if (lease.isExpired(currentTime)) {
                    leaseStore.remove(quotaKey);
                }
                else {
                    boolean compatible = lease.hasRemainingCapacity()
                            && lease.getAllocatedCapacity() == allocationCapacity
                            && nodeId.equals(lease.getNodeId());

                    if (compatible) {
                        return existingLease;
                    }

                    boolean released = leaseCoordinator.releaseLease(lease);
                    if (!released) {
                        return Optional.empty();
                    }
                    leaseStore.remove(quotaKey);
                }
            }

            Optional<QuotaLease> newLease = leaseCoordinator.acquireLease(
                    quotaKey,
                    nodeId,
                    allocationCapacity,
                    leaseDuration);

            newLease.ifPresent(leaseStore::save);
            return newLease;
        }
    }

    @Override
    public LeaseConsumptionResult tryConsume(QuotaLease lease, Instant currentTime) {
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                throw new IllegalStateException("Allocator is shutting down");
            }

            LeaseConsumptionResult result =
                    leaseCoordinator.tryConsume(lease, nodeId, currentTime);

            if (!result.isConsumed()) {
                leaseStore.remove(lease.getQuotaKey());
                leaseCoordinator.releaseLease(lease);
                return result;
            }

            if (result.getRemainingCapacity() == 0) {
                leaseStore.remove(lease.getQuotaKey());
                leaseCoordinator.releaseLease(lease);
            }

            return result;
        }
    }

    @Override
    public void releaseAll() {
        synchronized (lifecycleLock) {
            if (shuttingDown) {
                return;
            }

            shuttingDown = true;
            List<RuntimeException> failures = new ArrayList<>();

            for (QuotaLease lease : leaseStore.findAll()) {
                if (!nodeId.equals(lease.getNodeId())) {
                    continue;
                }

                try {
                    boolean released = leaseCoordinator.releaseLease(lease);
                    if (released) {
                        leaseStore.remove(lease.getQuotaKey());
                    }
                    else {
                        failures.add(new IllegalStateException(
                                "Lease " + lease.getLeaseId()
                                        + " could not be released during shutdown"));
                    }
                }
                catch (RuntimeException exception) {
                    failures.add(exception);
                }
            }

            if (!failures.isEmpty()) {
                IllegalStateException shutdownException =
                        new IllegalStateException(
                                "Failed to release " + failures.size()
                                        + " lease(s) during shutdown");

                failures.forEach(shutdownException::addSuppressed);
                throw shutdownException;
            }
        }
    }
}