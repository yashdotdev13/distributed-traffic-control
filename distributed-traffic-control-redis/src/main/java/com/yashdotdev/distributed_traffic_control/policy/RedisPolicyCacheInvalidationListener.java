package com.yashdotdev.distributed_traffic_control.policy;

import java.util.Objects;

public class RedisPolicyCacheInvalidationListener implements PolicyChangeListener {

    private final RedisPolicyStore policyStore;

    public RedisPolicyCacheInvalidationListener(RedisPolicyStore policyStore) {
        this.policyStore = Objects.requireNonNull(policyStore);
    }

    @Override
    public void onPolicyChange(PolicyChangeEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        policyStore.clearCache();
    }

}