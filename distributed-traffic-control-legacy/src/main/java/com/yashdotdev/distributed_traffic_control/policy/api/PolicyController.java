package com.yashdotdev.distributed_traffic_control.policy.api;

import com.yashdotdev.distributed_traffic_control.policy.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/policies")
@RequiredArgsConstructor
public class PolicyController {

    private final PolicyManagementService policyManagementService;

    @PostMapping
    public ResponseEntity<PolicyResponse> createPolicy(@Valid @RequestBody PolicyCreateRequest request) {

        TrafficPolicy policy = toPolicy(request);
        TrafficPolicy registeredPolicy = policyManagementService.registerPolicy(request.getResource(), policy);
        return ResponseEntity.ok(toResponse(request.getResource(), registeredPolicy));
    }

    @GetMapping
    public ResponseEntity<?> getPolicies(@RequestParam(required = false) String resource) {

        if (resource != null) {
            return policyManagementService.findPolicy(resource).map(policy -> ResponseEntity.ok(toResponse(resource, policy))).orElseGet(() -> ResponseEntity.notFound().build());
        }

        List<PolicyResponse> policies = policyManagementService.findAllPolicies().stream().map(registration -> toResponse(registration.resource(), registration.policy())).toList();
        return ResponseEntity.ok(policies);
    }

    @PutMapping
    public ResponseEntity<PolicyResponse> updatePolicy(@RequestParam String resource, @Valid @RequestBody PolicyCreateRequest request) {
        TrafficPolicy policy = toPolicy(request);
        TrafficPolicy updatedPolicy = policyManagementService.updatePolicy(resource, policy);
        return ResponseEntity.ok(toResponse(resource, updatedPolicy));
    }

    @DeleteMapping
    public ResponseEntity<Void> removePolicy(@RequestParam String resource) {
        policyManagementService.removePolicy(resource);
        return ResponseEntity.noContent().build();
    }


    @PostMapping("/activate")
    public ResponseEntity<PolicyResponse> activatePolicy(
            @RequestParam String resource) {

        if (resource.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        try {
            TrafficPolicy policy =
                    policyManagementService.activatePolicy(resource);
            return ResponseEntity.ok(toResponse(resource, policy));
        } catch (PolicyNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/deactivate")
    public ResponseEntity<PolicyResponse> deactivatePolicy(
            @RequestParam String resource) {

        if (resource.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        try {
            TrafficPolicy policy =
                    policyManagementService.deactivatePolicy(resource);
            return ResponseEntity.ok(toResponse(resource, policy));
        } catch (PolicyNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/scoped")
    public ResponseEntity<ScopedPolicyResponse> createScopedPolicy(
            @Valid @RequestBody ScopedPolicyCreateRequest request) {

        try {
            PolicyScope scope = new PolicyScope(request.getLevel(), request.getIdentifier());
            TrafficPolicy policy = toPolicy(request);

            TrafficPolicy registeredPolicy =
                    policyManagementService.registerPolicy(scope, policy);

            return ResponseEntity.ok(toScopedResponse(scope, registeredPolicy));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/scoped")
    public ResponseEntity<ScopedPolicyResponse> getScopedPolicy(
            @RequestParam PolicyLevel level,
            @RequestParam(required = false) String identifier) {

        try {
            PolicyScope scope = new PolicyScope(level, identifier);

            return policyManagementService.findPolicy(scope)
                    .map(policy -> ResponseEntity.ok(toScopedResponse(scope, policy)))
                    .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/scoped")
    public ResponseEntity<ScopedPolicyResponse> updateScopedPolicy(
            @RequestParam PolicyLevel level,
            @RequestParam(required = false) String identifier,
            @Valid @RequestBody ScopedPolicyCreateRequest request) {

        try {
            PolicyScope scope = new PolicyScope(level, identifier);
            TrafficPolicy policy = toPolicy(request);

            TrafficPolicy updatedPolicy =
                    policyManagementService.updatePolicy(scope, policy);

            return ResponseEntity.ok(toScopedResponse(scope, updatedPolicy));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        } catch (PolicyNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/scoped")
    public ResponseEntity<Void> removeScopedPolicy(
            @RequestParam PolicyLevel level,
            @RequestParam(required = false) String identifier) {

        try {
            PolicyScope scope = new PolicyScope(level, identifier);
            policyManagementService.removePolicy(scope);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        }
    }

    @PostMapping("/scoped/activate")
    public ResponseEntity<ScopedPolicyResponse> activateScopedPolicy(
            @RequestParam PolicyLevel level,
            @RequestParam(required = false) String identifier) {

        try {
            PolicyScope scope = new PolicyScope(level, identifier);
            TrafficPolicy policy = policyManagementService.activatePolicy(scope);
            return ResponseEntity.ok(toScopedResponse(scope, policy));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        } catch (PolicyNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/scoped/deactivate")
    public ResponseEntity<ScopedPolicyResponse> deactivateScopedPolicy(
            @RequestParam PolicyLevel level,
            @RequestParam(required = false) String identifier) {

        try {
            PolicyScope scope = new PolicyScope(level, identifier);
            TrafficPolicy policy = policyManagementService.deactivatePolicy(scope);
            return ResponseEntity.ok(toScopedResponse(scope, policy));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        } catch (PolicyNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }

    private TrafficPolicy toPolicy(ScopedPolicyCreateRequest request) {
        return new TrafficPolicy(
                request.getPolicyId(),
                request.getName(),
                request.getType(),
                request.getStatus(),
                request.getCapacity(),
                request.getRefillRate(),
                request.getWindowDuration(),
                request.getCreatedAt()
        );
    }

    private ScopedPolicyResponse toScopedResponse(
            PolicyScope scope,
            TrafficPolicy policy) {

        return new ScopedPolicyResponse(
                policy.getPolicyId(),
                policy.getName(),
                policy.getType(),
                policy.getStatus(),
                policy.getCapacity(),
                policy.getRefillRate(),
                policy.getWindowDuration(),
                policy.getCreatedAt(),
                policy.getVersion(),
                scope.level(),
                scope.identifier()
        );
    }

    private TrafficPolicy toPolicy(PolicyCreateRequest request) {
        return new TrafficPolicy(request.getPolicyId(), request.getName(), request.getType(), request.getStatus(), request.getCapacity(), request.getRefillRate(), request.getWindowDuration(), request.getCreatedAt());
    }

    private PolicyResponse toResponse(String resource, TrafficPolicy policy) {
        return new PolicyResponse(
                policy.getPolicyId(),
                policy.getName(),
                policy.getType(),
                policy.getStatus(),
                policy.getCapacity(),
                policy.getRefillRate(),
                policy.getWindowDuration(),
                policy.getCreatedAt(),
                policy.getVersion(),
                resource
        );
    }
}