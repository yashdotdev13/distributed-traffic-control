package com.yashdotdev.distributed_traffic_control.policy;

public class PolicyVersionConflictException extends RuntimeException {

    public PolicyVersionConflictException(String message) {
        super(message);
    }
}