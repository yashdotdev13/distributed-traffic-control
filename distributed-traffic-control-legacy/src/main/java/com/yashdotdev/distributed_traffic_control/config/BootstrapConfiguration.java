package com.yashdotdev.distributed_traffic_control.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BootstrapConfiguration {

    @Bean
    @ConditionalOnMissingBean(GlobalCapacityBootstrap.class)
    public GlobalCapacityBootstrap globalCapacityBootstrap(
            com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator leaseCoordinator,
            com.yashdotdev.distributed_traffic_control.policy.PolicyStore policyStore,
            com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy defaultTrafficPolicy,
            @org.springframework.beans.factory.annotation.Value(
                    "${allocation.bootstrap.max-attempts:5}") int maxAttempts,
            @org.springframework.beans.factory.annotation.Value(
                    "${allocation.bootstrap.retry-delay-ms:1000}") long retryDelayMs) {

        return new GlobalCapacityBootstrap(
                leaseCoordinator,
                policyStore,
                defaultTrafficPolicy,
                maxAttempts,
                retryDelayMs);
    }

    @Bean
    @ConditionalOnMissingBean(RedisConnectionConfigurationValidator.class)
    public RedisConnectionConfigurationValidator redisConnectionConfigurationValidator(
            org.springframework.boot.data.redis.autoconfigure.DataRedisProperties redisProperties) {

        return new RedisConnectionConfigurationValidator(redisProperties);
    }
}