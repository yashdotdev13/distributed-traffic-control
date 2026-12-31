package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.allocation.AllocationStrategyConfiguration;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.RedisLeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.TokenBucketCoordinator;

import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.RedisQuotaCoordinator;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class RedisTrafficControlAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(
                            RedisTrafficControlAutoConfiguration.class,
                            CoreTrafficControlAutoConfiguration.class,
                            AllocationStrategyConfiguration.class
                    ))
                    .withBean(StringRedisTemplate.class,
                            () -> mock(StringRedisTemplate.class))
                    .withBean(JsonMapper.class,
                            () -> mock(JsonMapper.class))
                    .withBean(RedisMessageListenerContainer.class,
                            () -> mock(RedisMessageListenerContainer.class));

    @Test
    void shouldRegisterRedisLeaseCoordinator() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();

            assertThat(context.getBean(RedisLeaseCoordinator.class))
                    .isNotNull();

            assertThat(context.getBean(LeaseCoordinator.class))
                    .isInstanceOf(RedisLeaseCoordinator.class);

            assertThat(context.getBean(TokenBucketCoordinator.class))
                    .isInstanceOf(RedisLeaseCoordinator.class);

            assertThat(context.getBean(LeaseCoordinator.class))
                    .isSameAs(context.getBean(TokenBucketCoordinator.class));
        });
    }

    @Test
    void shouldAllowCustomRedisLeaseCoordinator() {
        RedisLeaseCoordinator customCoordinator =
                new RedisLeaseCoordinator(
                        mock(StringRedisTemplate.class));

        contextRunner
                .withBean(RedisLeaseCoordinator.class, () -> customCoordinator)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context.getBean(RedisLeaseCoordinator.class))
                            .isSameAs(customCoordinator);
                });
    }

    @Test
    void shouldRegisterRedisQuotaCoordinator() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();

            assertThat(context.getBean(QuotaCoordinator.class))
                    .isInstanceOf(RedisQuotaCoordinator.class);
        });
    }

    @Test
    void shouldAllowCustomQuotaCoordinator() {
        QuotaCoordinator customCoordinator = mock(QuotaCoordinator.class);

        contextRunner
                .withBean(QuotaCoordinator.class, () -> customCoordinator)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context.getBean(QuotaCoordinator.class))
                            .isSameAs(customCoordinator);
                });
    }
}
