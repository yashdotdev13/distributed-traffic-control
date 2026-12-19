package com.yashdotdev.distributed_traffic_control.policy;

public class NoOpPolicyChangeListener implements PolicyChangeListener {

    @Override
    public void onPolicyChange(PolicyChangeEvent event) {
        // No-op. Cache invalidation will be implemented in PR #13.
    }
}