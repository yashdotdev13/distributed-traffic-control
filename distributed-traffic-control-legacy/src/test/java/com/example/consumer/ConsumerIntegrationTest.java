package com.example.consumer;

import com.yashdotdev.distributed_traffic_control.config.GlobalCapacityBootstrap;
import com.yashdotdev.distributed_traffic_control.config.RedisConnectionConfigurationValidator;
import com.yashdotdev.distributed_traffic_control.config.TrafficControlAutoConfiguration;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.policy.PolicyProvider;
import com.yashdotdev.distributed_traffic_control.policy.PolicyStore;
import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.quota.QuotaConsumptionResult;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficDecisionStatus;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import com.yashdotdev.distributed_traffic_control.traffic.algorithm.TokenBucketTrafficControlAlgorithm;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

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

                    assertThat(context)
                            .hasSingleBean(RedisConnectionConfigurationValidator.class);
                    assertThat(context)
                            .hasBean("customRedisConnectionConfigurationValidator");
                    assertThat(context)
                            .doesNotHaveBean("redisConnectionConfigurationValidator");
                });
    }

    @Test
    void shouldUseConsumerProvidedTrafficControlAlgorithm() {
        contextRunner
                .withUserConfiguration(CustomAlgorithmBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context)
                            .hasSingleBean(TokenBucketTrafficControlAlgorithm.class);
                    assertThat(context)
                            .hasBean("customTokenBucketTrafficControlAlgorithm");
                    assertThat(context)
                            .doesNotHaveBean("tokenBucketTrafficControlAlgorithm");
                });
    }

    @Test
    void shouldRejectRequestWhenNoMatchingPolicyExists() {
        contextRunner
                .withUserConfiguration(NoMatchingPolicyBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    TrafficControlService service =
                            context.getBean(TrafficControlService.class);

                    TrafficRequest request = new TrafficRequest(
                            "request-1",
                            new TrafficSubject("user-1", TrafficSubjectType.USER),
                            "resource-1",
                            Instant.now()
                    );

                    var decision = service.evaluate(request);

                    assertThat(decision.getStatus())
                            .isEqualTo(TrafficDecisionStatus.REJECTED);
                    assertThat(decision.isAllowed()).isFalse();
                });
    }

    @Test
    void shouldAllowRequestWhenMatchingPolicyHasAvailableQuota() {
        contextRunner
                .withUserConfiguration(AvailableQuotaBeans.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    TrafficControlService service =
                            context.getBean(TrafficControlService.class);

                    TrafficRequest request = new TrafficRequest(
                            "request-2",
                            new TrafficSubject("user-1", TrafficSubjectType.USER),
                            "resource-1",
                            Instant.now()
                    );

                    var decision = service.evaluate(request);

                    assertThat(decision.getStatus())
                            .isEqualTo(TrafficDecisionStatus.ALLOWED);
                    assertThat(decision.isAllowed()).isTrue();
                });
    }

    @TestConfiguration(proxyBeanMethods = false)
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

    @TestConfiguration(proxyBeanMethods = false)
    static class CustomBootstrapBeans {

        @Bean
        GlobalCapacityBootstrap customGlobalCapacityBootstrap(
                LeaseCoordinator leaseCoordinator,
                PolicyStore policyStore,
                TrafficPolicy defaultTrafficPolicy) {

            return new GlobalCapacityBootstrap(
                    leaseCoordinator,
                    policyStore,
                    defaultTrafficPolicy,
                    3,
                    500
            );
        }

        @Bean
        RedisConnectionConfigurationValidator customRedisConnectionConfigurationValidator(
                DataRedisProperties redisProperties) {

            return new RedisConnectionConfigurationValidator(redisProperties);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CustomAlgorithmBeans {

        @Bean
        TokenBucketTrafficControlAlgorithm customTokenBucketTrafficControlAlgorithm(
                java.time.Clock clock) {

            return new TokenBucketTrafficControlAlgorithm(clock);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class NoMatchingPolicyBeans {

        @Bean
        @Primary
        PolicyProvider noMatchingPolicyProvider() {
            return new PolicyProvider() {

                @Override
                public Optional<TrafficPolicy> findPolicy(TrafficRequest request) {
                    return Optional.empty();
                }

                @Override
                public List<TrafficPolicy> findPolicies(TrafficRequest request) {
                    return List.of();
                }
            };
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AvailableQuotaBeans {

        @Bean
        @Primary
        PolicyProvider availableQuotaPolicyProvider() {
            TrafficPolicy policy = new TrafficPolicy(
                    "test-policy",
                    "Test Policy",
                    TrafficPolicyType.FIXED_WINDOW,
                    PolicyStatus.ACTIVE,
                    100,
                    10,
                    Instant.now()
            );

            return new PolicyProvider() {

                @Override
                public Optional<TrafficPolicy> findPolicy(TrafficRequest request) {
                    return Optional.of(policy);
                }

                @Override
                public List<TrafficPolicy> findPolicies(TrafficRequest request) {
                    return List.of(policy);
                }
            };
        }

        @Bean
        @Primary
        QuotaCoordinator testQuotaCoordinator() {
            return (quotaKey, policy) ->
                    new QuotaConsumptionResult(
                            true,
                            policy.getCapacity() - 1
                    );
        }
    }
}

