package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.allocation.TrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.lease.RedisLeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.policy.PolicyChangeListener;
import com.yashdotdev.distributed_traffic_control.policy.PolicyChangePublisher;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyCacheInvalidationListener;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyChangePublisher;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyChangeSubscriber;
import com.yashdotdev.distributed_traffic_control.policy.RedisPolicyStore;

import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.RedisQuotaCoordinator;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@AutoConfiguration
@AutoConfigureBefore(CoreTrafficControlAutoConfiguration.class)
@ConditionalOnClass(StringRedisTemplate.class)
@EnableConfigurationProperties({
        RedisKeyProperties.class,
        FailureHandlingProperties.class
})
public class RedisTrafficControlAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RedisKeyBuilder redisKeyBuilder(RedisKeyProperties properties) {
        return new RedisKeyBuilder(properties.getKeyNamespace());
    }

    @Bean
    @ConditionalOnMissingBean(RedisLeaseCoordinator.class)
    public RedisLeaseCoordinator redisLeaseCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder redisKeyBuilder,
            Clock clock,
            ObjectProvider<ObservationRegistry> observationRegistryProvider) {

        return new RedisLeaseCoordinator(
                redisTemplate,
                redisKeyBuilder,
                clock,
                observationRegistryProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean(QuotaCoordinator.class)
    public QuotaCoordinator redisQuotaCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder redisKeyBuilder,
            Clock clock,
            TrafficControlAlgorithmResolver algorithmResolver,
            ObjectProvider<ObservationRegistry> observationRegistryProvider) {

        return new RedisQuotaCoordinator(
                redisTemplate,
                redisKeyBuilder,
                clock,
                algorithmResolver,
                observationRegistryProvider.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean(RedisPolicyStore.class)
    public RedisPolicyStore redisPolicyStore(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder redisKeyBuilder) {
        return new RedisPolicyStore(redisTemplate, redisKeyBuilder);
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
    @ConditionalOnMissingBean(PolicyChangeListener.class)
    public PolicyChangeListener policyChangeListener(
            RedisPolicyStore policyStore) {
        return new RedisPolicyCacheInvalidationListener(policyStore);
    }

    @Bean
    @ConditionalOnMissingBean
    public RedisPolicyChangeSubscriber redisPolicyChangeSubscriber(
            JsonMapper jsonMapper,
            PolicyChangeListener policyChangeListener) {
        return new RedisPolicyChangeSubscriber(
                jsonMapper,
                policyChangeListener);
    }

    @Bean
    @ConditionalOnMissingBean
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
}
