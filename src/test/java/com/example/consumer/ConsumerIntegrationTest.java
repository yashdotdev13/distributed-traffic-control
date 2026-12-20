package com.example.consumer;

import com.yashdotdev.distributed_traffic_control.config.TrafficControlAutoConfiguration;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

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
}