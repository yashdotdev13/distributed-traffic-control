package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.allocation.*;
import com.yashdotdev.distributed_traffic_control.lease.*;
import com.yashdotdev.distributed_traffic_control.policy.InMemoryPolicyProvider;
import com.yashdotdev.distributed_traffic_control.policy.PolicyProvider;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.InMemoryQuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.traffic.DefaultTrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.*;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.util.Map;

@AutoConfiguration
public class CoreTrafficControlAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock trafficControlClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean({
            LeaseCoordinator.class,
            TokenBucketCoordinator.class
    })
    public InMemoryLeaseCoordinator leaseCoordinator(Clock clock) {
        return new InMemoryLeaseCoordinator(clock);
    }

    @Bean
    @ConditionalOnMissingBean(LeaseStore.class)
    public LeaseStore leaseStore() {
        return new InMemoryLeaseStore();
    }

    @Bean
    @ConditionalOnMissingBean(TokenBucketCoordinator.class)
    public TokenBucketCoordinator tokenBucketCoordinator() {
        return new InMemoryTokenBucketCoordinator();
    }

    @Bean
    @ConditionalOnMissingBean
    public TokenBucketTrafficControlAlgorithm tokenBucketTrafficControlAlgorithm(
            Clock clock) {
        return new TokenBucketTrafficControlAlgorithm(clock);
    }

    @Bean
    @ConditionalOnMissingBean
    public FixedWindowTrafficControlAlgorithm fixedWindowTrafficControlAlgorithm(
            Clock clock) {
        return new FixedWindowTrafficControlAlgorithm(clock);
    }

    @Bean
    @ConditionalOnMissingBean
    public SlidingWindowTrafficControlAlgorithm slidingWindowTrafficControlAlgorithm(
            Clock clock) {
        return new SlidingWindowTrafficControlAlgorithm(clock);
    }

    @Bean
    @ConditionalOnMissingBean(TrafficControlAlgorithmResolver.class)
    public TrafficControlAlgorithmResolver trafficControlAlgorithmResolver(
            TokenBucketTrafficControlAlgorithm tokenBucket,
            FixedWindowTrafficControlAlgorithm fixedWindow,
            SlidingWindowTrafficControlAlgorithm slidingWindow) {

        return new InMemoryTrafficControlAlgorithmResolver(
                Map.of(
                        TrafficPolicyType.TOKEN_BUCKET, tokenBucket,
                        TrafficPolicyType.FIXED_WINDOW, fixedWindow,
                        TrafficPolicyType.SLIDING_WINDOW, slidingWindow
                )
        );
    }

    @Bean
    @ConditionalOnMissingBean(QuotaCoordinator.class)
    public QuotaCoordinator quotaCoordinator(
            Clock clock,
            TrafficControlAlgorithmResolver algorithmResolver) {
        return new InMemoryQuotaCoordinator(clock, algorithmResolver);
    }

    @Bean
    @ConditionalOnMissingBean(CapacityAllocator.class)
    public CapacityAllocator capacityAllocator(
            LeaseCoordinator leaseCoordinator,
            AllocationStrategy allocationStrategy,
            AllocationProperties properties,
            LeaseStore leaseStore,
            Clock clock) {

        return new InMemoryCapacityAllocator(
                leaseCoordinator,
                allocationStrategy,
                properties.getNodeId(),
                properties.getLeaseDuration(),
                leaseStore,
                clock
        );
    }

    @Bean
    @ConditionalOnMissingBean(PolicyProvider.class)
    public InMemoryPolicyProvider policyProvider() {
        return new InMemoryPolicyProvider();
    }

    @Bean
    @ConditionalOnMissingBean(TrafficControlService.class)
    public TrafficControlService trafficControlService(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator) {

        return new DefaultTrafficControlService(
                policyProvider,
                quotaCoordinator,
                capacityAllocator
        );
    }
}
