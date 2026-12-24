package com.yashdotdev.distributed_traffic_control.allocation;

import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;

public class FixedAllocationStrategy implements AllocationStrategy {

    private final Long leaseCapacity;

    /**
     * Preserves the original behavior where allocation capacity
     * is the policy capacity.
     */
    public FixedAllocationStrategy() {
        this.leaseCapacity = null;
    }

    public FixedAllocationStrategy(long leaseCapacity) {
        if (leaseCapacity <= 0) {
            throw new IllegalArgumentException(
                    "lease capacity must be greater than zero");
        }
        this.leaseCapacity = leaseCapacity;
    }

    @Override
    public long determineCapacity(TrafficPolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("policy must not be null");
        }

        if (policy.getCapacity() <= 0) {
            throw new IllegalArgumentException(
                    "policy capacity must be greater than zero");
        }

        if (leaseCapacity == null) {
            return policy.getCapacity();
        }

        return Math.min(policy.getCapacity(), leaseCapacity);
    }
}