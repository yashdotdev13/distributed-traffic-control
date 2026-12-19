package com.yashdotdev.distributed_traffic_control.policy.api;

import com.yashdotdev.distributed_traffic_control.policy.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PolicyController.class)
class PolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PolicyManagementService policyManagementService;

    @Test
    void shouldCreatePolicy() throws Exception {

        TrafficPolicy policy = new TrafficPolicy(
                "orders-policy",
                "Orders Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.registerPolicy(
                eq("/api/orders"),
                any(TrafficPolicy.class)
        )).thenReturn(policy);

        mockMvc.perform(
                        post("/api/v1/policies")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "policyId": "orders-policy",
                                          "name": "Orders Policy",
                                          "type": "TOKEN_BUCKET",
                                          "status": "ACTIVE",
                                          "capacity": 100,
                                          "refillRate": 10,
                                          "windowDuration": null,
                                          "createdAt": "2026-09-04T00:00:00Z",
                                          "resource": "/api/orders"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.policyId")
                                .value("orders-policy")
                )
                .andExpect(
                        jsonPath("$.name")
                                .value("Orders Policy")
                )
                .andExpect(
                        jsonPath("$.type")
                                .value("TOKEN_BUCKET")
                )
                .andExpect(
                        jsonPath("$.status")
                                .value("ACTIVE")
                )
                .andExpect(
                        jsonPath("$.capacity")
                                .value(100)
                )
                .andExpect(
                        jsonPath("$.refillRate")
                                .value(10)
                )
                .andExpect(
                        jsonPath("$.resource")
                                .value("/api/orders")
                );

        verify(policyManagementService)
                .registerPolicy(
                        eq("/api/orders"),
                        any(TrafficPolicy.class)
                );
    }

    @Test
    void shouldCreateFixedWindowPolicy() throws Exception {

        TrafficPolicy policy = new TrafficPolicy(
                "orders-fixed-window",
                "Orders Fixed Window Policy",
                TrafficPolicyType.FIXED_WINDOW,
                PolicyStatus.ACTIVE,
                10,
                1,
                Duration.ofMinutes(1),
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.registerPolicy(
                eq("/api/orders"),
                any(TrafficPolicy.class)
        )).thenReturn(policy);

        mockMvc.perform(
                        post("/api/v1/policies")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "policyId": "orders-fixed-window",
                                          "name": "Orders Fixed Window Policy",
                                          "type": "FIXED_WINDOW",
                                          "status": "ACTIVE",
                                          "capacity": 10,
                                          "refillRate": 1,
                                          "windowDuration": "PT1M",
                                          "createdAt": "2026-09-04T00:00:00Z",
                                          "resource": "/api/orders"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.policyId")
                                .value("orders-fixed-window")
                )
                .andExpect(
                        jsonPath("$.type")
                                .value("FIXED_WINDOW")
                )
                .andExpect(
                        jsonPath("$.windowDuration")
                                .value("PT1M")
                );

        verify(policyManagementService)
                .registerPolicy(
                        eq("/api/orders"),
                        any(TrafficPolicy.class)
                );
    }

    @Test
    void shouldDeletePolicy() throws Exception {

        mockMvc.perform(
                        delete("/api/v1/policies")
                                .param(
                                        "resource",
                                        "/api/orders"
                                )
                )
                .andExpect(status().isNoContent());

        verify(policyManagementService)
                .removePolicy("/api/orders");
    }

    @Test
    void shouldReturnBadRequestForInvalidPolicyRequest()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/policies")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "policyId": "",
                                          "name": "",
                                          "type": null,
                                          "status": null,
                                          "capacity": 0,
                                          "refillRate": 0,
                                          "windowDuration": null,
                                          "createdAt": null,
                                          "resource": ""
                                        }
                                        """)
                )
                .andExpect(status().isBadRequest());
    }


    @Test
    void shouldActivatePolicy() throws Exception {
        TrafficPolicy policy = new TrafficPolicy(
                "orders-policy", "Orders Policy",
                TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.ACTIVE,
                100, 10, null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.activatePolicy("/api/orders"))
                .thenReturn(policy);

        mockMvc.perform(post("/api/v1/policies/activate")
                        .param("resource", "/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyId").value("orders-policy"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.resource").value("/api/orders"));

        verify(policyManagementService).activatePolicy("/api/orders");
    }

    @Test
    void shouldDeactivatePolicy() throws Exception {
        TrafficPolicy policy = new TrafficPolicy(
                "orders-policy", "Orders Policy",
                TrafficPolicyType.TOKEN_BUCKET, PolicyStatus.INACTIVE,
                100, 10, null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.deactivatePolicy("/api/orders"))
                .thenReturn(policy);

        mockMvc.perform(post("/api/v1/policies/deactivate")
                        .param("resource", "/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyId").value("orders-policy"))
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.resource").value("/api/orders"));

        verify(policyManagementService).deactivatePolicy("/api/orders");
    }

    @Test
    void shouldReturnNotFoundWhenActivatingMissingPolicy() throws Exception {
        when(policyManagementService.activatePolicy("/api/missing"))
                .thenThrow(new PolicyNotFoundException("/api/missing"));

        mockMvc.perform(post("/api/v1/policies/activate")
                        .param("resource", "/api/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldReturnNotFoundWhenDeactivatingMissingPolicy() throws Exception {
        when(policyManagementService.deactivatePolicy("/api/missing"))
                .thenThrow(new PolicyNotFoundException("/api/missing"));

        mockMvc.perform(post("/api/v1/policies/deactivate")
                        .param("resource", "/api/missing"))
                .andExpect(status().isNotFound());
    }
    @Test
    void shouldReturnBadRequestForBlankResourceWhenActivatingPolicy() throws Exception {
        mockMvc.perform(post("/api/v1/policies/activate")
                        .param("resource", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldCreateTenantScopedPolicy() throws Exception {
        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy",
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        PolicyScope scope = PolicyScope.tenant("tenant-123");

        when(policyManagementService.registerPolicy(
                eq(scope),
                any(TrafficPolicy.class)
        )).thenReturn(policy);

        mockMvc.perform(post("/api/v1/policies/scoped")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "policyId": "tenant-policy",
                              "name": "Tenant Policy",
                              "type": "TOKEN_BUCKET",
                              "status": "ACTIVE",
                              "capacity": 100,
                              "refillRate": 10,
                              "windowDuration": null,
                              "createdAt": "2026-09-04T00:00:00Z",
                              "level": "TENANT",
                              "identifier": "tenant-123"
                            }
                            """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyId").value("tenant-policy"))
                .andExpect(jsonPath("$.level").value("TENANT"))
                .andExpect(jsonPath("$.identifier").value("tenant-123"));

        verify(policyManagementService).registerPolicy(
                eq(scope),
                any(TrafficPolicy.class)
        );
    }

    @Test
    void shouldFindTenantScopedPolicy() throws Exception {
        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy",
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        PolicyScope scope = PolicyScope.tenant("tenant-123");

        when(policyManagementService.findPolicy(scope))
                .thenReturn(Optional.of(policy));

        mockMvc.perform(get("/api/v1/policies/scoped")
                        .param("level", "TENANT")
                        .param("identifier", "tenant-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyId").value("tenant-policy"))
                .andExpect(jsonPath("$.level").value("TENANT"))
                .andExpect(jsonPath("$.identifier").value("tenant-123"));

        verify(policyManagementService).findPolicy(scope);
    }

    @Test
    void shouldUpdateTenantScopedPolicy() throws Exception {
        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy",
                "Updated Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        PolicyScope scope = PolicyScope.tenant("tenant-123");

        when(policyManagementService.updatePolicy(
                eq(scope),
                any(TrafficPolicy.class)
        )).thenReturn(policy);

        mockMvc.perform(put("/api/v1/policies/scoped")
                        .param("level", "TENANT")
                        .param("identifier", "tenant-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "policyId": "tenant-policy",
                              "name": "Updated Tenant Policy",
                              "type": "TOKEN_BUCKET",
                              "status": "ACTIVE",
                              "capacity": 200,
                              "refillRate": 20,
                              "windowDuration": null,
                              "createdAt": "2026-09-04T00:00:00Z",
                              "level": "TENANT",
                              "identifier": "tenant-123"
                            }
                            """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Tenant Policy"))
                .andExpect(jsonPath("$.capacity").value(200))
                .andExpect(jsonPath("$.level").value("TENANT"));

        verify(policyManagementService).updatePolicy(
                eq(scope),
                any(TrafficPolicy.class)
        );
    }

    @Test
    void shouldDeleteTenantScopedPolicy() throws Exception {
        PolicyScope scope = PolicyScope.tenant("tenant-123");

        doNothing().when(policyManagementService).removePolicy(scope);

        mockMvc.perform(delete("/api/v1/policies/scoped")
                        .param("level", "TENANT")
                        .param("identifier", "tenant-123"))
                .andExpect(status().isNoContent());

        verify(policyManagementService).removePolicy(scope);
    }

    @Test
    void shouldActivateTenantScopedPolicy() throws Exception {
        PolicyScope scope = PolicyScope.tenant("tenant-123");

        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy",
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.activatePolicy(scope))
                .thenReturn(policy);

        mockMvc.perform(post("/api/v1/policies/scoped/activate")
                        .param("level", "TENANT")
                        .param("identifier", "tenant-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.level").value("TENANT"));

        verify(policyManagementService).activatePolicy(scope);
    }

    @Test
    void shouldDeactivateTenantScopedPolicy() throws Exception {
        PolicyScope scope = PolicyScope.tenant("tenant-123");

        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy",
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.INACTIVE,
                100,
                10,
                null,
                Instant.parse("2026-09-04T00:00:00Z")
        );

        when(policyManagementService.deactivatePolicy(scope))
                .thenReturn(policy);

        mockMvc.perform(post("/api/v1/policies/scoped/deactivate")
                        .param("level", "TENANT")
                        .param("identifier", "tenant-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.level").value("TENANT"));

        verify(policyManagementService).deactivatePolicy(scope);
    }

    @Test
    void shouldRejectGlobalPolicyWithIdentifier() throws Exception {
        mockMvc.perform(post("/api/v1/policies/scoped")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "policyId": "global-policy",
                              "name": "Global Policy",
                              "type": "TOKEN_BUCKET",
                              "status": "ACTIVE",
                              "capacity": 100,
                              "refillRate": 10,
                              "createdAt": "2026-09-04T00:00:00Z",
                              "level": "GLOBAL",
                              "identifier": "invalid-id"
                            }
                            """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(policyManagementService);
    }
}