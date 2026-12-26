package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.RedisLeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.policy.PolicyChangeListener;
import com.yashdotdev.distributed_traffic_control.policy.PolicyChangePublisher;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyCacheInvalidationListener;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyChangePublisher;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyChangeSubscriber;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyStore;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

import io.micrometer.observation.ObservationRegistry;

@Configuration
public class RedisInfrastructureConfiguration {

    @Bean
    @ConditionalOnMissingBean(RedisKeyBuilder.class)
    public RedisKeyBuilder redisKeyBuilder(RedisKeyProperties properties) {
        return new RedisKeyBuilder(properties.getKeyNamespace());
    }

    @Bean
    @ConditionalOnMissingBean(RedisPolicyStore.class)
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
    @ConditionalOnMissingBean(LeaseCoordinator.class)
    public LeaseCoordinator leaseCoordinator(
            StringRedisTemplate redisTemplate,
            java.time.Clock clock,
            ObservationRegistry observationRegistry,
            RedisKeyBuilder redisKeyBuilder) {
        return new RedisLeaseCoordinator(
                redisTemplate,
                redisKeyBuilder,
                clock,
                observationRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(PolicyChangePublisher.class)
    public PolicyChangePublisher policyChangePublisher(
            StringRedisTemplate redisTemplate,
            JsonMapper jsonMapper,
            RedisKeyBuilder redisKeyBuilder) {
        return new RedisPolicyChangePublisher(
                redisTemplate,
                jsonMapper,
                redisKeyBuilder);
    }

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisKeyBuilder redisKeyBuilder,
            RedisPolicyChangeSubscriber subscriber) {

        RedisMessageListenerContainer container =
                new RedisMessageListenerContainer();

        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                subscriber,
                new ChannelTopic(redisKeyBuilder.policyChangesChannel()));

        return container;
    }

    @Bean
    public PolicyChangeListener policyChangeListener(RedisPolicyStore policyStore) {
        return new RedisPolicyCacheInvalidationListener(policyStore);
    }

    @Bean
    public RedisPolicyChangeSubscriber redisPolicyChangeSubscriber(
            JsonMapper jsonMapper,
            PolicyChangeListener policyChangeListener) {
        return new RedisPolicyChangeSubscriber(
                jsonMapper,
                policyChangeListener);
    }
}