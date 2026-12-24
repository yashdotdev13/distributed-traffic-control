package com.yashdotdev.distributed_traffic_control.policy;

import java.util.Objects;

public record PolicyScope(PolicyLevel level, String identifier) {

    public PolicyScope {
        Objects.requireNonNull(level, "level must not be null");

        if (level == PolicyLevel.GLOBAL) {
            if (identifier != null) {
                throw new IllegalArgumentException(
                        "Global scope must not have an identifier"
                );
            }
        } else if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException(
                    "identifier must not be null or blank"
            );
        }
    }

    public static PolicyScope global() {
        return new PolicyScope(PolicyLevel.GLOBAL, null);
    }

    public static PolicyScope tenant(String tenantId) {
        return new PolicyScope(PolicyLevel.TENANT, tenantId);
    }

    public static PolicyScope user(String userId) {
        return new PolicyScope(PolicyLevel.USER, userId);
    }

    public static PolicyScope resource(String resource) {
        return new PolicyScope(PolicyLevel.RESOURCE, resource);
    }
}