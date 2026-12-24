package com.yashdotdev.distributed_traffic_control.traffic;

import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import com.yashdotdev.distributed_traffic_control.lease.DistributedTokenBucket;
import com.yashdotdev.distributed_traffic_control.lease.GlobalCapacityKey;
import com.yashdotdev.distributed_traffic_control.lease.LeaseConsumptionResult;
import com.yashdotdev.distributed_traffic_control.lease.QuotaLease;
import com.yashdotdev.distributed_traffic_control.monitoring.TrafficControlMetrics;
import com.yashdotdev.distributed_traffic_control.policy.PolicyProvider;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.QuotaConsumptionResult;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.dao.DataAccessException;

import java.util.List;
import java.util.Optional;

public class TrafficDecisionEngine {

    private final PolicyProvider policyProvider;
    private final QuotaCoordinator quotaCoordinator;
    private final CapacityAllocator capacityAllocator;
    private final TrafficControlMetrics metrics;
    private final ObservationRegistry observationRegistry;
    private final DistributedTokenBucket distributedTokenBucket;
    private final RedisFailureStrategy redisFailureStrategy;

    public TrafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator) {
        this(policyProvider, quotaCoordinator, capacityAllocator,
                null, null, null);
    }

    public TrafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator,
            TrafficControlMetrics metrics) {
        this(policyProvider, quotaCoordinator, capacityAllocator,
                metrics, null, null);
    }

    public TrafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator,
            TrafficControlMetrics metrics,
            ObservationRegistry observationRegistry) {
        this(policyProvider, quotaCoordinator, capacityAllocator,
                metrics, observationRegistry, null);
    }

    public TrafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator,
            TrafficControlMetrics metrics,
            ObservationRegistry observationRegistry,
            DistributedTokenBucket distributedTokenBucket) {
        this(
                policyProvider,
                quotaCoordinator,
                capacityAllocator,
                metrics,
                observationRegistry,
                distributedTokenBucket,
                RedisFailureStrategy.FAIL_CLOSED);
    }

    public TrafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator,
            TrafficControlMetrics metrics,
            ObservationRegistry observationRegistry,
            DistributedTokenBucket distributedTokenBucket,
            RedisFailureStrategy redisFailureStrategy) {

        this.policyProvider = policyProvider;
        this.quotaCoordinator = quotaCoordinator;
        this.capacityAllocator = capacityAllocator;
        this.metrics = metrics;
        this.observationRegistry = observationRegistry;
        this.distributedTokenBucket = distributedTokenBucket;
        this.redisFailureStrategy = redisFailureStrategy;
    }

    public TrafficDecision evaluate(TrafficRequest request) {
        try {
            return observe(
                    "traffic.decision",
                    () -> evaluateDecision(request));
        }
        catch (DataAccessException exception) {
            if (redisFailureStrategy == RedisFailureStrategy.FAIL_OPEN) {
                recordAllowed();

                return new TrafficDecision(
                        TrafficDecisionStatus.ALLOWED,
                        "Request allowed due to Redis failure (fail-open)",
                        0);
            }

            recordRejected();

            return new TrafficDecision(
                    TrafficDecisionStatus.REJECTED,
                    "Request rejected due to Redis failure (fail-closed)",
                    0);
        }
    }

    private TrafficDecision evaluateDecision(TrafficRequest request) {
        Timer.Sample timer = null;

        if (metrics != null) {
            timer = metrics.startDecisionTimer();
        }

        try {
            List<TrafficPolicy> policies = observe(
                    "traffic.policy.lookup",
                    () -> policyProvider.findPolicies(request));

            if (policies.isEmpty()) {
                recordRejected();

                return new TrafficDecision(
                        TrafficDecisionStatus.REJECTED,
                        "No traffic policy found",
                        0);
            }

            long remainingCapacity = Long.MAX_VALUE;

            for (TrafficPolicy policy : policies) {
                TrafficDecision decision = evaluatePolicy(policy, request);

                if (decision.getStatus() == TrafficDecisionStatus.REJECTED) {
                    recordRejected();
                    return decision;
                }

                remainingCapacity = Math.min(
                        remainingCapacity,
                        decision.getRemainingCapacity());
            }

            recordAllowed();

            return new TrafficDecision(
                    TrafficDecisionStatus.ALLOWED,
                    "Request allowed",
                    remainingCapacity);

        }
        finally {
            if (timer != null) {
                metrics.recordDecisionDuration(timer);
            }
        }
    }

    private TrafficDecision evaluatePolicy(
            TrafficPolicy trafficPolicy,
            TrafficRequest request) {

        if (!trafficPolicy.isActive()) {
            return new TrafficDecision(
                    TrafficDecisionStatus.REJECTED,
                    "Traffic policy is inactive",
                    0);
        }

        QuotaKey quotaKey = new QuotaKey(
                trafficPolicy.getPolicyId(),
                request.getSubject(),
                request.getResource());

        if (trafficPolicy.getType() == TrafficPolicyType.TOKEN_BUCKET) {

            if (distributedTokenBucket == null) {
                throw new IllegalStateException(
                        "Distributed token bucket is required for TOKEN_BUCKET policies");
            }

            GlobalCapacityKey capacityKey = new GlobalCapacityKey(
                    trafficPolicy.getPolicyId(),
                    request.getResource());

            long remainingCapacity = observe(
                    "traffic.token-bucket.consume",
                    () -> distributedTokenBucket.tryConsume(
                            capacityKey,
                            trafficPolicy.getCapacity(),
                            trafficPolicy.getRefillRate(),
                            request.getRequestedAt()));

            if (remainingCapacity >= 0) {
                return new TrafficDecision(
                        TrafficDecisionStatus.ALLOWED,
                        "Request allowed",
                        remainingCapacity);
            }

            recordQuotaExhausted();

            return new TrafficDecision(
                    TrafficDecisionStatus.REJECTED,
                    "Traffic quota exhausted",
                    0);
        }

        QuotaConsumptionResult consumptionResult = observe(
                "traffic.quota.evaluate",
                () -> quotaCoordinator.tryConsume(quotaKey, trafficPolicy));

        if (consumptionResult.isConsumed()) {
            return new TrafficDecision(
                    TrafficDecisionStatus.ALLOWED,
                    "Request allowed",
                    consumptionResult.getRemainingCapacity());
        }

        recordQuotaExhausted();
        recordLeaseAllocationAttempt();

        Optional<QuotaLease> lease = observe(
                "traffic.lease.allocate",
                () -> capacityAllocator.allocate(trafficPolicy, quotaKey));

        if (lease.isEmpty()) {
            recordLeaseAllocationFailure();

            return new TrafficDecision(
                    TrafficDecisionStatus.REJECTED,
                    "Traffic quota exhausted",
                    consumptionResult.getRemainingCapacity());
        }

        recordLeaseAllocationSuccess();

        LeaseConsumptionResult leaseConsumptionResult = observe(
                "traffic.lease.consume",
                () -> capacityAllocator.tryConsume(
                        lease.get(),
                        request.getRequestedAt()));

        if (!leaseConsumptionResult.isConsumed()) {
            return new TrafficDecision(
                    TrafficDecisionStatus.REJECTED,
                    "Traffic quota exhausted",
                    leaseConsumptionResult.getRemainingCapacity());
        }

        return new TrafficDecision(
                TrafficDecisionStatus.ALLOWED,
                "Request allowed",
                leaseConsumptionResult.getRemainingCapacity());
    }

    private <T> T observe(
            String name,
            java.util.function.Supplier<T> operation) {

        if (observationRegistry == null) {
            return operation.get();
        }

        return Observation.createNotStarted(name, observationRegistry)
                .observe(operation);
    }

    private void recordAllowed() {
        if (metrics != null) {
            metrics.recordAllowed();
        }
    }

    private void recordRejected() {
        if (metrics != null) {
            metrics.recordRejected();
        }
    }

    private void recordQuotaExhausted() {
        if (metrics != null) {
            metrics.recordQuotaExhausted();
        }
    }

    private void recordLeaseAllocationAttempt() {
        if (metrics != null) {
            metrics.recordLeaseAllocationAttempt();
        }
    }

    private void recordLeaseAllocationSuccess() {
        if (metrics != null) {
            metrics.recordLeaseAllocationSuccess();
        }
    }

    private void recordLeaseAllocationFailure() {
        if (metrics != null) {
            metrics.recordLeaseAllocationFailure();
        }
    }
}
