package com.yashdotdev.distributed_traffic_control.allocation;

import com.yashdotdev.distributed_traffic_control.config.CoreTrafficControlAutoConfiguration;
import com.yashdotdev.distributed_traffic_control.lease.InMemoryLeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.InMemoryLeaseStore;
import com.yashdotdev.distributed_traffic_control.lease.LeaseCoordinator;
import com.yashdotdev.distributed_traffic_control.lease.LeaseStore;
import com.yashdotdev.distributed_traffic_control.quota.InMemoryQuotaCoordinator;
import com.yashdotdev.distributed_traffic_control.quota.QuotaCoordinator;

import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class CoreTrafficControlAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(
                            CoreTrafficControlAutoConfiguration.class,
                            AllocationStrategyConfiguration.class
                    ));

    @Test
    void shouldRegisterDefaultInMemoryBeans() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();

            assertThat(context.getBean(LeaseCoordinator.class))
                    .isInstanceOf(InMemoryLeaseCoordinator.class);

            assertThat(context.getBean(LeaseStore.class))
                    .isInstanceOf(InMemoryLeaseStore.class);

            assertThat(context.getBean(QuotaCoordinator.class))
                    .isInstanceOf(InMemoryQuotaCoordinator.class);

            assertThat(context.getBean(CapacityAllocator.class))
                    .isInstanceOf(InMemoryCapacityAllocator.class);

            assertThat(context).hasSingleBean(AllocationStrategy.class);
        });
    }

    @Test
    void shouldAllowCustomLeaseCoordinator() {
        InMemoryLeaseCoordinator customCoordinator =
                new InMemoryLeaseCoordinator();

        contextRunner
                .withBean(LeaseCoordinator.class, () -> customCoordinator)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context.getBean(LeaseCoordinator.class))
                            .isSameAs(customCoordinator);
                });
    }
}
