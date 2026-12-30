package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RedisPolicyChangeIntegrationTest {

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private RedisKeyBuilder redisKeyBuilder;

    @Test
    void shouldPropagatePolicyChangeToMultipleGateways() throws Exception {
        CountDownLatch gatewayOneLatch = new CountDownLatch(1);
        CountDownLatch gatewayTwoLatch = new CountDownLatch(1);

        AtomicReference<PolicyChangeEvent> gatewayOneEvent =
                new AtomicReference<>();
        AtomicReference<PolicyChangeEvent> gatewayTwoEvent =
                new AtomicReference<>();

        PolicyChangeListener gatewayOneListener = event -> {
            gatewayOneEvent.set(event);
            gatewayOneLatch.countDown();
        };

        PolicyChangeListener gatewayTwoListener = event -> {
            gatewayTwoEvent.set(event);
            gatewayTwoLatch.countDown();
        };

        RedisMessageListenerContainer gatewayOne =
                createGateway(gatewayOneListener);

        RedisMessageListenerContainer gatewayTwo =
                createGateway(gatewayTwoListener);

        try {
            gatewayOne.start();
            gatewayTwo.start();

            PolicyChangeEvent event = new PolicyChangeEvent(
                    PolicyChangeType.UPDATED,
                    PolicyScope.tenant("tenant-123"),
                    null,
                    "policy-123",
                    2,
                    Instant.parse("2026-12-19T10:00:00Z")
            );

            RedisPolicyChangePublisher publisher =
                    new RedisPolicyChangePublisher(
                            redisTemplate,
                            jsonMapper,
                            redisKeyBuilder
                    );

            publisher.publish(event);

            assertTrue(
                    gatewayOneLatch.await(5, TimeUnit.SECONDS),
                    "Gateway one did not receive the policy change"
            );

            assertTrue(
                    gatewayTwoLatch.await(5, TimeUnit.SECONDS),
                    "Gateway two did not receive the policy change"
            );

            assertEquals(event, gatewayOneEvent.get());
            assertEquals(event, gatewayTwoEvent.get());
        } finally {
            gatewayOne.destroy();
            gatewayTwo.destroy();
        }
    }

    @Test
    void shouldInvalidateGatewayCacheAfterRemotePolicyUpdate() throws Exception {
        RedisPolicyStore gatewayOneStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        RedisPolicyStore gatewayTwoStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope scope = PolicyScope.resource(
                "cache-invalidation-" + java.util.UUID.randomUUID()
        );

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "cache-policy",
                "Cache Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                java.time.Duration.ofSeconds(60),
                Instant.now(),
                1
        );

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "cache-policy",
                "Cache Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                java.time.Duration.ofSeconds(60),
                Instant.now(),
                2
        );

        CountDownLatch invalidationLatch = new CountDownLatch(1);

        PolicyChangeListener cacheInvalidationListener =
                new RedisPolicyCacheInvalidationListener(gatewayOneStore);

        PolicyChangeListener listener = event -> {
            cacheInvalidationListener.onPolicyChange(event);
            invalidationLatch.countDown();
        };

        RedisMessageListenerContainer gateway =
                createGateway(listener);

        try {
            gateway.start();

            gatewayOneStore.registerPolicy(scope, originalPolicy);

            // Populate gateway one's local cache.
            assertEquals(
                    1,
                    gatewayOneStore.findPolicy(scope).orElseThrow().getVersion()
            );

            // Simulate an update from another gateway.
            gatewayTwoStore.registerPolicy(scope, updatedPolicy);

            RedisPolicyChangePublisher publisher =
                    new RedisPolicyChangePublisher(
                            redisTemplate,
                            jsonMapper,
                            redisKeyBuilder
                    );

            publisher.publish(new PolicyChangeEvent(
                    PolicyChangeType.UPDATED,
                    scope,
                    null,
                    updatedPolicy.getPolicyId(),
                    updatedPolicy.getVersion(),
                    Instant.now()
            ));

            assertTrue(
                    invalidationLatch.await(5, TimeUnit.SECONDS),
                    "Gateway did not receive the cache invalidation event"
            );

            // Gateway one must now read the updated policy from Redis.
            assertEquals(
                    2,
                    gatewayOneStore.findPolicy(scope).orElseThrow().getVersion()
            );
        } finally {
            gateway.destroy();
            gatewayOneStore.removePolicy(scope);
        }
    }

    private RedisMessageListenerContainer createGateway(
            PolicyChangeListener listener
    ) {
        RedisMessageListenerContainer container =
                new RedisMessageListenerContainer();

        container.setConnectionFactory(connectionFactory);

        container.addMessageListener(
                new RedisPolicyChangeSubscriber(jsonMapper, listener),
                new ChannelTopic(redisKeyBuilder.policyChangesChannel())
        );

        container.afterPropertiesSet();

        return container;
    }
}
