package com.example.consumer;

import com.yashdotdev.distributed_traffic_control.config.GlobalCapacityBootstrap;
import com.yashdotdev.distributed_traffic_control.config.RedisConnectionConfigurationValidator;
import com.yashdotdev.distributed_traffic_control.config.TrafficControlAutoConfiguration;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.TokenBucketTrafficControlAlgorithm;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class ConsumerIntegrationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(ConsumerApplication.class);

    @Test
    void shouldDiscoverTrafficControlServiceThroughSpringBootAutoConfiguration() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(TrafficControlService.class);
        });
    }

    @Test
    void shouldRegisterTrafficControlAutoConfigurationInMetadata() {
        var candidates = ImportCandidates.load(
                AutoConfiguration.class,
                getClass().getClassLoader()
        );

        assertThat(candidates.getCandidates())
                .contains(TrafficControlAutoConfiguration.class.getName());
    }

    @Test
    void shouldUseConsumerProvidedBeansInsteadOfDefaultImplementations() {
        contextRunner
                .withUserConfiguration(CustomExtensionBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context).hasSingleBean(TrafficControlService.class);
                    assertThat(context).hasBean("customTrafficControlService");
                    assertThat(context).doesNotHaveBean("trafficControlService");

                    assertThat(context).hasSingleBean(QuotaCoordinator.class);
                    assertThat(context).hasBean("customQuotaCoordinator");
                    assertThat(context).doesNotHaveBean("quotaCoordinator");
                });
    }

    @Test
    void shouldRegisterDefaultBootstrapComponents() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(GlobalCapacityBootstrap.class);
            assertThat(context).hasSingleBean(RedisConnectionConfigurationValidator.class);
        });
    }

    @Test
    void shouldUseConsumerProvidedBootstrapComponents() {
        contextRunner
                .withUserConfiguration(CustomBootstrapBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context).hasSingleBean(GlobalCapacityBootstrap.class);
                    assertThat(context).hasBean("customGlobalCapacityBootstrap");
                    assertThat(context).doesNotHaveBean("globalCapacityBootstrap");

                    assertThat(context).hasSingleBean(RedisConnectionConfigurationValidator.class);
                    assertThat(context).hasBean("customRedisConnectionConfigurationValidator");
                    assertThat(context).doesNotHaveBean("redisConnectionConfigurationValidator");
                });
    }

    @Test
    void shouldUseConsumerProvidedTrafficControlAlgorithm() {
        contextRunner
                .withUserConfiguration(CustomAlgorithmBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context).hasSingleBean(TokenBucketTrafficControlAlgorithm.class);
                    assertThat(context).hasBean("customTokenBucketTrafficControlAlgorithm");
                    assertThat(context).doesNotHaveBean("tokenBucketTrafficControlAlgorithm");
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomExtensionBeans {

        @Bean
        TrafficControlService customTrafficControlService() {
            return request -> null;
        }

        @Bean
        QuotaCoordinator customQuotaCoordinator() {
            return (quotaKey, policy) -> null;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomBootstrapBeans {

        @Bean
        GlobalCapacityBootstrap customGlobalCapacityBootstrap(
                LeaseCoordinator leaseCoordinator,
                TrafficPolicy defaultTrafficPolicy) {
            return new GlobalCapacityBootstrap(
                    leaseCoordinator,
                    defaultTrafficPolicy,
                    3,
                    500);
        }

        @Bean
        RedisConnectionConfigurationValidator customRedisConnectionConfigurationValidator(
                DataRedisProperties redisProperties) {
            return new RedisConnectionConfigurationValidator(redisProperties);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomAlgorithmBeans {

        @Bean
        TokenBucketTrafficControlAlgorithm customTokenBucketTrafficControlAlgorithm(
                java.time.Clock clock) {
            return new TokenBucketTrafficControlAlgorithm(clock);
        }
    }
}