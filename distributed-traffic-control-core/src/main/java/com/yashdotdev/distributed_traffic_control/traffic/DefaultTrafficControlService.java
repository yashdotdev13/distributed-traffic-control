package com.yashdotdev.distributed_traffic_control.traffic;

import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import com.yashdotdev.distributed_traffic_control.lease.LeaseConsumptionResult;
import com.yashdotdev.distributed_traffic_control.lease.QuotaLease;
import com.yashdotdev.distributed_traffic_control.policy.PolicyProvider;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.quota.QuotaConsumptionResult;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class DefaultTrafficControlService implements TrafficControlService {

    private final PolicyProvider policyProvider;
    private final QuotaCoordinator quotaCoordinator;
    private final CapacityAllocator capacityAllocator;

    public DefaultTrafficControlService(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator) {

        this.policyProvider = Objects.requireNonNull(policyProvider);
        this.quotaCoordinator = Objects.requireNonNull(quotaCoordinator);
        this.capacityAllocator = Objects.requireNonNull(capacityAllocator);
    }

    @Override
    public TrafficDecision evaluate(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        List<TrafficPolicy> policies = policyProvider.findPolicies(request);

        if (policies.isEmpty()) {
            return rejected("No traffic policy found", 0);
        }

        long remainingCapacity = Long.MAX_VALUE;

        for (TrafficPolicy policy : policies) {

            if (!policy.isActive()) {
                return rejected("Traffic policy is inactive", 0);
            }

            QuotaKey quotaKey = new QuotaKey(
                    policy.getPolicyId(),
                    request.getSubject(),
                    request.getResource()
            );

            QuotaConsumptionResult result =
                    quotaCoordinator.tryConsume(quotaKey, policy);

            long policyRemainingCapacity;

            if (result.isConsumed()) {
                policyRemainingCapacity = result.getRemainingCapacity();
            } else {
                Optional<QuotaLease> lease =
                        capacityAllocator.allocate(policy, quotaKey);

                if (lease.isEmpty()) {
                    return rejected(
                            "Traffic quota exhausted",
                            result.getRemainingCapacity()
                    );
                }

                LeaseConsumptionResult leaseResult =
                        capacityAllocator.tryConsume(
                                lease.get(),
                                request.getRequestedAt()
                        );

                if (!leaseResult.isConsumed()) {
                    return rejected(
                            "Traffic quota exhausted",
                            leaseResult.getRemainingCapacity()
                    );
                }

                policyRemainingCapacity =
                        leaseResult.getRemainingCapacity();
            }

            remainingCapacity = Math.min(
                    remainingCapacity,
                    policyRemainingCapacity
            );
        }

        return new TrafficDecision(
                TrafficDecisionStatus.ALLOWED,
                "Request allowed",
                remainingCapacity
        );
    }

    private TrafficDecision rejected(String reason, long remainingCapacity) {
        return new TrafficDecision(
                TrafficDecisionStatus.REJECTED,
                reason,
                remainingCapacity
        );
    }
}
