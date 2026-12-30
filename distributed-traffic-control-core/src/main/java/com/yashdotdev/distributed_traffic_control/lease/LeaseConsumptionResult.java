package com.yashdotdev.distributed_traffic_control.lease;

public class LeaseConsumptionResult {

    private final boolean consumed;
    private final long remainingCapacity;

    public LeaseConsumptionResult(boolean consumed, long remainingCapacity) {
        this.consumed = consumed;
        this.remainingCapacity = remainingCapacity;
    }

    public boolean isConsumed() {
        return consumed;
    }

    public long getRemainingCapacity() {
        return remainingCapacity;
    }
}