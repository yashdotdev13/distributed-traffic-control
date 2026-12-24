package com.yashdotdev.distributed_traffic_control.policy;

public interface PolicyChangePublisher {

    void publish(PolicyChangeEvent event);
}