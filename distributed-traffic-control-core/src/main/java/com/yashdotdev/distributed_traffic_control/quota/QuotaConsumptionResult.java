package com.yashdotdev.distributed_traffic_control.quota;

public class QuotaConsumptionResult {

    private final boolean consumed;
    private final long remainingCapacity;

    public QuotaConsumptionResult(boolean consumed, long remainingCapacity) {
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
