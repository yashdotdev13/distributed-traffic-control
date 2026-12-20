package com.yashdotdev.consumer;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ConsumerIntegrationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(ConsumerApplication.class);

    @Test
    void shouldNotDiscoverLibraryConfigurationThroughConsumerComponentScan() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(TrafficControlService.class);
        });
    }
}
