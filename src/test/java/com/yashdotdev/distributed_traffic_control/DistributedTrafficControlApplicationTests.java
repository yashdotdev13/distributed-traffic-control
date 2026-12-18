package com.yashdotdev.distributed_traffic_control;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

@SpringBootTest
class DistributedTrafficControlApplicationTests {

	@Autowired
	private Environment environment;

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
}
