package com.example.consumer;

import com.yashdotdev.distributed_traffic_control.traffic.TrafficControlService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class ConsumerAutoConfigurationTest {

    @Autowired
    private TrafficControlService trafficControlService;

    @Test
    void shouldAutoConfigureTrafficControlService() {
        assertNotNull(trafficControlService);
    }
}
