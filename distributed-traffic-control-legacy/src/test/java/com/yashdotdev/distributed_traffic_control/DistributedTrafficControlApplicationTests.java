package com.yashdotdev.distributed_traffic_control;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import com.yashdotdev.distributed_traffic_control.config.FailureHandlingProperties;
import com.yashdotdev.distributed_traffic_control.traffic.RedisFailureStrategy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

@SpringBootTest
class DistributedTrafficControlApplicationTests {

	@Autowired
	private Environment environment;

	@Autowired
	private FailureHandlingProperties failureHandlingProperties;

	@Test
	void contextLoads() {
	}

	@Test
	void shouldLoadRedisTimeoutConfiguration() {
		assertEquals(
				Duration.ofSeconds(2),
				environment.getProperty(
						"spring.data.redis.connect-timeout", Duration.class));

		assertEquals(
				Duration.ofSeconds(2),
				environment.getProperty(
						"spring.data.redis.timeout", Duration.class));
	}

	@Test
	void shouldUseFailClosedAsDefaultRedisFailureStrategy() {
		assertEquals(
				RedisFailureStrategy.FAIL_CLOSED,
				failureHandlingProperties.getRedisStrategy());
	}
}

