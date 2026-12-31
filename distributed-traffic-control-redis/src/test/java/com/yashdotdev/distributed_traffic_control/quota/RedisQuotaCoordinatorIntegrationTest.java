package com.yashdotdev.distributed_traffic_control.quota;

import com.yashdotdev.distributed_traffic_control.allocation.TrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.policy.PolicyStatus;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;

import io.micrometer.observation.ObservationRegistry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Testcontainers
class RedisQuotaCoordinatorIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7.4-alpine")
                    .withExposedPorts(6379);

    private LettuceConnectionFactory connectionFactory;

    private RedisQuotaCoordinator coordinatorA;
    private RedisQuotaCoordinator coordinatorB;

    @BeforeEach
    void setUp() {
        connectionFactory = new LettuceConnectionFactory(
                REDIS.getHost(),
                REDIS.getMappedPort(6379)
        );

        connectionFactory.afterPropertiesSet();
        connectionFactory.start();

        StringRedisTemplate redisTemplate =
                new StringRedisTemplate(connectionFactory);

        redisTemplate.afterPropertiesSet();

        redisTemplate.getConnectionFactory()
                .getConnection()
                .serverCommands()
                .flushDb();

        RedisKeyBuilder keyBuilder =
                new RedisKeyBuilder("test");

        TrafficControlAlgorithmResolver algorithmResolver =
                mock(TrafficControlAlgorithmResolver.class);

        coordinatorA = new RedisQuotaCoordinator(
                redisTemplate,
                keyBuilder,
                Clock.systemUTC(),
                algorithmResolver,
                ObservationRegistry.NOOP
        );

        coordinatorB = new RedisQuotaCoordinator(
                redisTemplate,
                keyBuilder,
                Clock.systemUTC(),
                algorithmResolver,
                ObservationRegistry.NOOP
        );
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void shouldShareQuotaAcrossCoordinatorInstances() {

        QuotaKey quotaKey = new QuotaKey(
                "policy-1",
                new TrafficSubject(
                        "user-101",
                        TrafficSubjectType.USER
                ),
                "/api/orders"
        );

        TrafficPolicy policy = new TrafficPolicy(
                "policy-1",
                "User Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        QuotaConsumptionResult firstResult =
                coordinatorA.tryConsume(quotaKey, policy);

        QuotaConsumptionResult secondResult =
                coordinatorB.tryConsume(quotaKey, policy);

        assertThat(firstResult.isConsumed()).isTrue();
        assertThat(firstResult.getRemainingCapacity()).isEqualTo(9);

        assertThat(secondResult.isConsumed()).isTrue();
        assertThat(secondResult.getRemainingCapacity()).isEqualTo(8);
    }

    @Test
    void shouldMaintainIndependentQuotaForDifferentSubjects() {

        QuotaKey userOneKey = new QuotaKey(
                "policy-1",
                new TrafficSubject(
                        "user-101",
                        TrafficSubjectType.USER
                ),
                "/api/orders"
        );

        QuotaKey userTwoKey = new QuotaKey(
                "policy-1",
                new TrafficSubject(
                        "user-102",
                        TrafficSubjectType.USER
                ),
                "/api/orders"
        );

        TrafficPolicy policy = new TrafficPolicy(
                "policy-1",
                "User Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        QuotaConsumptionResult userOneResult =
                coordinatorA.tryConsume(userOneKey, policy);

        QuotaConsumptionResult userTwoResult =
                coordinatorB.tryConsume(userTwoKey, policy);

        assertThat(userOneResult.isConsumed()).isTrue();
        assertThat(userOneResult.getRemainingCapacity()).isEqualTo(9);

        assertThat(userTwoResult.isConsumed()).isTrue();
        assertThat(userTwoResult.getRemainingCapacity()).isEqualTo(9);
    }

    @Test
    void shouldNotExceedQuotaDuringConcurrentConsumption() throws Exception {

        QuotaKey quotaKey = new QuotaKey(
                "policy-concurrent",
                new TrafficSubject(
                        "user-101",
                        TrafficSubjectType.USER
                ),
                "/api/orders"
        );

        TrafficPolicy policy = new TrafficPolicy(
                "policy-concurrent",
                "Concurrent Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        int threadCount = 50;

        ExecutorService executor =
                Executors.newFixedThreadPool(threadCount);

        try {
            List<Future<QuotaConsumptionResult>> futures =
                    new ArrayList<>();

            for (int i = 0; i < threadCount; i++) {
                final int index = i;

                futures.add(executor.submit(() -> {
                    RedisQuotaCoordinator coordinator =
                            index % 2 == 0 ? coordinatorA : coordinatorB;

                    return coordinator.tryConsume(quotaKey, policy);
                }));
            }

            int successfulRequests = 0;

            for (Future<QuotaConsumptionResult> future : futures) {
                if (future.get().isConsumed()) {
                    successfulRequests++;
                }
            }

            assertThat(successfulRequests).isEqualTo(10);

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldRefillTokensOverTime() throws Exception {

        QuotaKey quotaKey = new QuotaKey(
                "policy-refill",
                new TrafficSubject(
                        "user-101",
                        TrafficSubjectType.USER
                ),
                "/api/orders"
        );

        TrafficPolicy policy = new TrafficPolicy(
                "policy-refill",
                "Refill Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                2,
                Instant.now()
        );

        // Consume all 10 tokens.
        for (int i = 0; i < 10; i++) {
            assertThat(
                    coordinatorA.tryConsume(quotaKey, policy).isConsumed()
            ).isTrue();
        }

        // Bucket should now be empty.
        assertThat(
                coordinatorA.tryConsume(quotaKey, policy).isConsumed()
        ).isFalse();

        // Wait for approximately 1.5 seconds.
        Thread.sleep(1500);

        // Approximately 2 tokens should have refilled.
        int successfulRequests = 0;

        for (int i = 0; i < 5; i++) {
            if (coordinatorB.tryConsume(quotaKey, policy).isConsumed()) {
                successfulRequests++;
            }
        }

        assertThat(successfulRequests).isEqualTo(2);
    }

    @Test
    void shouldPreserveConsumedCapacityWhenCapacityIncreases() {

        QuotaKey quotaKey = new QuotaKey(
                "policy-capacity-increase",
                new TrafficSubject("user-101", TrafficSubjectType.USER),
                "/api/orders"
        );

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "policy-capacity-increase",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        // Consume 7 out of 10 tokens.
        for (int i = 0; i < 7; i++) {
            coordinatorA.tryConsume(quotaKey, initialPolicy);
        }

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "policy-capacity-increase",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                15,
                1,
                Instant.now()
        );

        QuotaConsumptionResult result =
                coordinatorB.tryConsume(quotaKey, updatedPolicy);

        // 15 capacity - 7 previously consumed - 1 current consumption = 7.
        assertThat(result.isConsumed()).isTrue();
        assertThat(result.getRemainingCapacity()).isEqualTo(7);
    }

    @Test
    void shouldPreserveConsumedCapacityWhenCapacityDecreases() {

        QuotaKey quotaKey = new QuotaKey(
                "policy-capacity-decrease",
                new TrafficSubject("user-101", TrafficSubjectType.USER),
                "/api/orders"
        );

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "policy-capacity-decrease",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        // Consume 7 tokens.
        for (int i = 0; i < 7; i++) {
            coordinatorA.tryConsume(quotaKey, initialPolicy);
        }

        TrafficPolicy reducedPolicy = new TrafficPolicy(
                "policy-capacity-decrease",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                5,
                1,
                Instant.now()
        );

        QuotaConsumptionResult deniedResult =
                coordinatorB.tryConsume(quotaKey, reducedPolicy);

        assertThat(deniedResult.isConsumed()).isFalse();

        // Increase capacity again. Previously consumed capacity remains 7.
        TrafficPolicy restoredPolicy = new TrafficPolicy(
                "policy-capacity-decrease",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                10,
                1,
                Instant.now()
        );

        QuotaConsumptionResult restoredResult =
                coordinatorA.tryConsume(quotaKey, restoredPolicy);

        assertThat(restoredResult.isConsumed()).isTrue();
        assertThat(restoredResult.getRemainingCapacity()).isEqualTo(2);
    }

    @Test
    void shouldApplyNewRefillRateAfterTransition() throws Exception {

        QuotaKey quotaKey = new QuotaKey(
                "policy-refill-transition",
                new TrafficSubject("user-101", TrafficSubjectType.USER),
                "/api/orders"
        );

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "policy-refill-transition",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                5,
                1,
                Instant.now()
        );

        // Consume all 5 tokens.
        for (int i = 0; i < 5; i++) {
            coordinatorA.tryConsume(quotaKey, initialPolicy);
        }

        Thread.sleep(1200);

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "policy-refill-transition",
                "Token Bucket",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                5,
                3,
                Instant.now()
        );

        // One token refills using the old rate (1), then gets consumed.
        QuotaConsumptionResult transitionResult =
                coordinatorB.tryConsume(quotaKey, updatedPolicy);

        assertThat(transitionResult.isConsumed()).isTrue();
        assertThat(transitionResult.getRemainingCapacity()).isEqualTo(0);

        Thread.sleep(1200);

        // New refill rate is 3 tokens per second.
        int successfulRequests = 0;

        for (int i = 0; i < 5; i++) {
            if (coordinatorA.tryConsume(quotaKey, updatedPolicy).isConsumed()) {
                successfulRequests++;
            }
        }

        assertThat(successfulRequests).isEqualTo(3);
    }
}
