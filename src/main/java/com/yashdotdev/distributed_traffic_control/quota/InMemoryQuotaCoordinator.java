package com.yashdotdev.distributed_traffic_control.quota;

import com.yashdotdev.distributed_traffic_control.allocation.InMemoryTrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.allocation.TokenBucketAlgorithm;
import com.yashdotdev.distributed_traffic_control.allocation.TrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.FixedWindowTrafficControlAlgorithm;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.SlidingWindowTrafficControlAlgorithm;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.TokenBucketTrafficControlAlgorithm;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.TrafficControlAlgorithm;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryQuotaCoordinator implements QuotaCoordinator {

    private final Map<String, Quota> quotas = new ConcurrentHashMap<>();
    private final Clock clock;
    private final TrafficControlAlgorithmResolver algorithmResolver;

    public InMemoryQuotaCoordinator() {
        this(Clock.systemUTC());
    }

    public InMemoryQuotaCoordinator(Clock clock) {

        this.clock = clock;
        TrafficControlAlgorithm tokenBucketAlgorithm = new TokenBucketTrafficControlAlgorithm(clock);
        TrafficControlAlgorithm fixedWindowAlgorithm = new FixedWindowTrafficControlAlgorithm(clock);
        TrafficControlAlgorithm slidingWindowAlgorithm = new SlidingWindowTrafficControlAlgorithm(clock);
        this.algorithmResolver = new InMemoryTrafficControlAlgorithmResolver(Map.of(TrafficPolicyType.TOKEN_BUCKET, tokenBucketAlgorithm, TrafficPolicyType.FIXED_WINDOW, fixedWindowAlgorithm, TrafficPolicyType.SLIDING_WINDOW, slidingWindowAlgorithm));
    }



    @Override
    public QuotaConsumptionResult tryConsume(QuotaKey quotaKey, TrafficPolicy policy) {

        String key = buildKey(quotaKey);

        Quota quota = quotas.computeIfAbsent(
                key,
                ignored -> {
                    Instant now = clock.instant();

                    Quota newQuota = new Quota(
                            quotaKey,
                            policy.getCapacity(),
                            policy.getCapacity(),
                            now
                    );

                    newQuota.updateRefillRate(
                            policy.getRefillRate(),
                            now
                    );

                    if (policy.getType() == TrafficPolicyType.FIXED_WINDOW) {
                        newQuota.updateWindowDuration(
                                Objects.requireNonNull(
                                        policy.getWindowDuration(),
                                        "windowDuration must not be null for FIXED_WINDOW"
                                ),
                                now
                        );
                    }

                    return newQuota;
                }
        );

        synchronized (quota) {
            if (quota.getCapacity() != policy.getCapacity()) {
                quota.updateCapacity(policy.getCapacity());
            }

            if (!quota.hasRefillRate(policy.getRefillRate())) {
                quota.transitionRefillRate(
                        policy.getRefillRate(),
                        clock.instant()
                );
            }

            if (policy.getType() == TrafficPolicyType.FIXED_WINDOW) {
                Duration newWindowDuration = Objects.requireNonNull(
                        policy.getWindowDuration(),
                        "windowDuration must not be null for FIXED_WINDOW"
                );

                if (!quota.hasWindowDuration(newWindowDuration)) {
                    Instant now = clock.instant();
                    Duration oldWindowDuration = quota.getAppliedWindowDuration();

                    // First respect expiration under the previous policy.
                    if (oldWindowDuration != null
                            && !now.isBefore(
                            quota.getWindowStartedAt().plus(oldWindowDuration)
                    )) {
                        quota.resetWindow(now);
                    }

                    // Apply the new duration from the policy-update boundary.
                    quota.updateWindowDuration(newWindowDuration, now);
                }
            }

            TrafficControlAlgorithm algorithm =
                    algorithmResolver.resolve(policy.getType());

            return algorithm.tryConsume(quota, policy);
        }
    }


    private String buildKey(QuotaKey quotaKey) {
        return String.join(":", quotaKey.getPolicyId(), quotaKey.getSubject().getType().name(), quotaKey.getSubject().getSubjectId(), quotaKey.getResources());
    }
}