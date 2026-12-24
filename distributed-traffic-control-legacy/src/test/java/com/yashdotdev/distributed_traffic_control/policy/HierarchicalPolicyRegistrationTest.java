package com.yashdotdev.distributed_traffic_control.policy;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class HierarchicalPolicyRegistrationTest {

    @Test
    void shouldCreateRegistration() {
        TrafficPolicy policy = new TrafficPolicy(
                "policy-1",
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );

        PolicyScope scope = PolicyScope.tenant("tenant-101");

        HierarchicalPolicyRegistration registration =
                new HierarchicalPolicyRegistration(scope, policy);

        assertEquals(scope, registration.scope());
        assertEquals(policy, registration.policy());
    }

    @Test
    void shouldRejectNullScope() {
        TrafficPolicy policy = createPolicy();

        assertThrows(
                NullPointerException.class,
                () -> new HierarchicalPolicyRegistration(null, policy)
        );
    }

    @Test
    void shouldRejectNullPolicy() {
        assertThrows(
                NullPointerException.class,
                () -> new HierarchicalPolicyRegistration(
                        PolicyScope.global(),
                        null
                )
        );
    }

    private TrafficPolicy createPolicy() {
        return new TrafficPolicy(
                "policy-1",
                "Global Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );
    }
}
