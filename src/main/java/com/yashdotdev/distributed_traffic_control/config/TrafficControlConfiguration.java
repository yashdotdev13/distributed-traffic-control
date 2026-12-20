package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.allocation.AllocationProperties;
import com.yashdotdev.distributed_traffic_control.allocation.AllocationStrategy;
import com.yashdotdev.distributed_traffic_control.allocation.AllocationStrategyConfiguration;
import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import com.yashdotdev.distributed_traffic_control.allocation.InMemoryCapacityAllocator;
import com.yashdotdev.distributed_traffic_control.allocation.InMemoryTrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.allocation.TrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.lease.DistributedTokenBucket;
import com.yashdotdev.distributed_traffic_control.lease.InMemoryLeaseStore;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.LeaseStore;
import com.yashdotdev.distributed_traffic_control.lease.RedisLeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.monitoring.TrafficControlMetrics;
import com.yashdotdev.distributed_traffic_control.policy.*;
import com.yashdotdev.distributed_traffic_control.quota.InMemoryQuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.traffic.DefaultTrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficDecisionEngine;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.FixedWindowTrafficControlAlgorithm;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.SlidingWindowTrafficControlAlgorithm;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.TokenBucketTrafficControlAlgorithm;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Map;

@Configuration
@Import(AllocationStrategyConfiguration.class)
@EnableConfigurationProperties({
        RedisKeyProperties.class,
        FailureHandlingProperties.class
})
public class TrafficControlConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public TrafficPolicy defaultTrafficPolicy(Clock clock) {
        return new TrafficPolicy(
                "default-policy",
                "Default Traffic Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                clock.instant());
    }

    @Bean
    public RedisPolicyStore policyStore(
            StringRedisTemplate redisTemplate,
            TrafficPolicy defaultTrafficPolicy,
            RedisKeyBuilder redisKeyBuilder) {

        RedisPolicyStore policyStore = new RedisPolicyStore(
                redisTemplate,
                redisKeyBuilder);

        policyStore.initializeDefaultPolicy(defaultTrafficPolicy);

        return policyStore;
    }

    @Bean
    public PolicyManagementService policyManagementService(
            PolicyStore policyStore,
            PolicyChangePublisher policyChangePublisher
    ) {
        return new DefaultPolicyManagementService(
                policyStore,
                policyChangePublisher
        );
    }

    @Bean
    public QuotaCoordinator quotaCoordinator(
            Clock clock,
            TrafficControlAlgorithmResolver algorithmResolver) {
        return new InMemoryQuotaCoordinator(clock, algorithmResolver);
    }

    @Bean
    public LeaseCoordinator leaseCoordinator(
            StringRedisTemplate redisTemplate,
            Clock clock,
            ObservationRegistry observationRegistry,
            RedisKeyBuilder redisKeyBuilder) {
        return new RedisLeaseCoordinator(
                redisTemplate,
                redisKeyBuilder,
                clock,
                observationRegistry);
    }

    @Bean
    public LeaseStore leaseStore() {
        return new InMemoryLeaseStore();
    }

    @Bean
    public CapacityAllocator capacityAllocator(
            LeaseCoordinator leaseCoordinator,
            AllocationStrategy allocationStrategy,
            AllocationProperties allocationProperties,
            LeaseStore leaseStore,
            Clock clock) {
        return new InMemoryCapacityAllocator(
                leaseCoordinator,
                allocationStrategy,
                allocationProperties,
                leaseStore,
                clock);
    }

    @Bean
    public TrafficDecisionEngine trafficDecisionEngine(
            PolicyProvider policyProvider,
            QuotaCoordinator quotaCoordinator,
            CapacityAllocator capacityAllocator,
            TrafficControlMetrics trafficControlMetrics,
            ObservationRegistry observationRegistry,
            DistributedTokenBucket distributedTokenBucket,
            FailureHandlingProperties failureHandlingProperties) {

        return new TrafficDecisionEngine(
                policyProvider,
                quotaCoordinator,
                capacityAllocator,
                trafficControlMetrics,
                observationRegistry,
                distributedTokenBucket,
                failureHandlingProperties.getRedisStrategy());
    }

    @Bean
    public TrafficControlService trafficControlService(
            TrafficDecisionEngine trafficDecisionEngine) {
        return new DefaultTrafficControlService(trafficDecisionEngine);
    }

    @Bean
    public TrafficControlMetrics trafficControlMetrics(MeterRegistry meterRegistry) {
        return new TrafficControlMetrics(meterRegistry);
    }

    @Bean
    public RedisKeyBuilder redisKeyBuilder(RedisKeyProperties properties) {
        return new RedisKeyBuilder(properties);
    }

    @Bean
    public TokenBucketTrafficControlAlgorithm tokenBucketTrafficControlAlgorithm(Clock clock) {
        return new TokenBucketTrafficControlAlgorithm(clock);
    }

    @Bean
    public FixedWindowTrafficControlAlgorithm fixedWindowTrafficControlAlgorithm(Clock clock) {
        return new FixedWindowTrafficControlAlgorithm(clock);
    }

    @Bean
    public SlidingWindowTrafficControlAlgorithm slidingWindowTrafficControlAlgorithm(Clock clock) {
        return new SlidingWindowTrafficControlAlgorithm(clock);
    }

    @Bean
    public TrafficControlAlgorithmResolver trafficControlAlgorithmResolver(
            TokenBucketTrafficControlAlgorithm tokenBucketTrafficControlAlgorithm,
            FixedWindowTrafficControlAlgorithm fixedWindowTrafficControlAlgorithm,
            SlidingWindowTrafficControlAlgorithm slidingWindowTrafficControlAlgorithm) {

        return new InMemoryTrafficControlAlgorithmResolver(Map.of(
                TrafficPolicyType.TOKEN_BUCKET, tokenBucketTrafficControlAlgorithm,
                TrafficPolicyType.FIXED_WINDOW, fixedWindowTrafficControlAlgorithm,
                TrafficPolicyType.SLIDING_WINDOW, slidingWindowTrafficControlAlgorithm));
    }

    @Bean
    public PolicyChangePublisher policyChangePublisher(
            StringRedisTemplate redisTemplate,
            JsonMapper jsonMapper,
            RedisKeyBuilder redisKeyBuilder
    ) {
        return new RedisPolicyChangePublisher(
                redisTemplate,
                jsonMapper,
                redisKeyBuilder
        );
    }

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisKeyBuilder redisKeyBuilder,
            RedisPolicyChangeSubscriber subscriber
    ) {
        RedisMessageListenerContainer container =
                new RedisMessageListenerContainer();

        container.setConnectionFactory(connectionFactory);

        container.addMessageListener(
                subscriber,
                new ChannelTopic(redisKeyBuilder.policyChangesChannel())
        );

        return container;
    }

    @Bean
    public PolicyChangeListener policyChangeListener(RedisPolicyStore policyStore) {
        return new RedisPolicyCacheInvalidationListener(policyStore);
    }

    @Bean
    public RedisPolicyChangeSubscriber redisPolicyChangeSubscriber(
            JsonMapper jsonMapper,
            PolicyChangeListener policyChangeListener
    ) {
        return new RedisPolicyChangeSubscriber(
                jsonMapper,
                policyChangeListener
        );
    }
}
