package com.yashdotdev.distributed_traffic_control.policy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolicyScopeTest {

    @Test
    void shouldCreateGlobalScopeWithoutIdentifier() {
        PolicyScope scope = PolicyScope.global();

        assertEquals(PolicyLevel.GLOBAL, scope.level());
        assertNull(scope.identifier());
    }

    @Test
    void shouldCreateTenantScope() {
        PolicyScope scope = PolicyScope.tenant("tenant-101");

        assertEquals(PolicyLevel.TENANT, scope.level());
        assertEquals("tenant-101", scope.identifier());
    }

    @Test
    void shouldCreateUserScope() {
        PolicyScope scope = PolicyScope.user("user-501");

        assertEquals(PolicyLevel.USER, scope.level());
        assertEquals("user-501", scope.identifier());
    }

    @Test
    void shouldCreateResourceScope() {
        PolicyScope scope = PolicyScope.resource("/api/orders");

        assertEquals(PolicyLevel.RESOURCE, scope.level());
        assertEquals("/api/orders", scope.identifier());
    }

    @Test
    void shouldRejectGlobalScopeWithIdentifier() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PolicyScope(PolicyLevel.GLOBAL, "global")
        );
    }

    @Test
    void shouldRejectNonGlobalScopeWithoutIdentifier() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PolicyScope(PolicyLevel.TENANT, null)
        );
    }

    @Test
    void shouldRejectBlankIdentifier() {
        assertThrows(
                IllegalArgumentException.class,
                () -> PolicyScope.user(" ")
        );
    }

    @Test
    void shouldRejectNullLevel() {
        assertThrows(
                NullPointerException.class,
                () -> new PolicyScope(null, null)
        );
    }
}
