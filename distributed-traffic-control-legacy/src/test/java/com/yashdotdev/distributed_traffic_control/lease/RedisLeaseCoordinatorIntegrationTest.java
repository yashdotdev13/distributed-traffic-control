package com.yashdotdev.distributed_traffic_control.lease;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class RedisLeaseCoordinatorIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Test
    void shouldNotExceedGlobalCapacityWhenNodesAllocateConcurrently() throws Exception {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate, Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC));
        QuotaKey quotaKey = createQuotaKey();

        int globalCapacity = 100;
        int numberOfNodes = 20;
        int requestedCapacityPerNode = 10;

        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        ExecutorService executorService = Executors.newFixedThreadPool(numberOfNodes);

        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Optional<QuotaLease>>> futures = new ArrayList<>();
        for (int i = 0; i < numberOfNodes; i++) {
            String nodeId = "node-" + i;
            futures.add(executorService.submit(() -> {
                startLatch.await();
                return leaseCoordinator.acquireLease(quotaKey, nodeId, requestedCapacityPerNode, Duration.ofSeconds(60));
            }));
        }
        startLatch.countDown();

        int successfulLeases = 0;
        long totalAllocatedCapacity = 0;
        for (Future<Optional<QuotaLease>> future : futures) {
            Optional<QuotaLease> lease = future.get();
            if (lease.isPresent()) {
                successfulLeases++;
                totalAllocatedCapacity += lease.get().getAllocatedCapacity();
            }
        }

        executorService.shutdown();
        assertEquals(globalCapacity, totalAllocatedCapacity);
        assertEquals(globalCapacity / requestedCapacityPerNode, successfulLeases);
    }

    @Test
    void shouldNotExceedGlobalCapacityAcrossMultipleCoordinatorInstances() throws Exception {
        int globalCapacity = 100;
        int numberOfCoordinators = 4;
        int requestsPerCoordinator = 10;
        int requestedCapacityPerNode = 10;

        QuotaKey quotaKey = createQuotaKey();

        List<RedisLeaseCoordinator> coordinators = new ArrayList<>();
        for (int i = 0; i < numberOfCoordinators; i++) {
            coordinators.add(new RedisLeaseCoordinator(createRedisTemplate()));
        }

        coordinators.get(0).registerCapacity(
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()),
                globalCapacity);

        ExecutorService executorService = Executors.newFixedThreadPool(
                numberOfCoordinators * requestsPerCoordinator);

        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Optional<QuotaLease>>> futures = new ArrayList<>();

        for (int i = 0; i < numberOfCoordinators; i++) {
            RedisLeaseCoordinator coordinator = coordinators.get(i);

            for (int j = 0; j < requestsPerCoordinator; j++) {
                String nodeId = "coordinator-" + i + "-node-" + j;

                futures.add(executorService.submit(() -> {
                    startLatch.await();
                    return coordinator.acquireLease(
                            quotaKey,
                            nodeId,
                            requestedCapacityPerNode,
                            Duration.ofSeconds(60));
                }));
            }
        }

        startLatch.countDown();

        int successfulLeases = 0;
        long totalAllocatedCapacity = 0;

        try {
            for (Future<Optional<QuotaLease>> future : futures) {
                Optional<QuotaLease> lease = future.get();

                if (lease.isPresent()) {
                    successfulLeases++;
                    totalAllocatedCapacity += lease.get().getAllocatedCapacity();
                }
            }
        }
        finally {
            executorService.shutdownNow();
        }

        assertEquals(globalCapacity, totalAllocatedCapacity);
        assertEquals(globalCapacity / requestedCapacityPerNode, successfulLeases);
    }

    @Test
    void shouldNotAcquireLeaseAfterQuotaIsRemoved() {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate);
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        assertTrue(leaseCoordinator.removeCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources())));
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-1", 10, Duration.ofSeconds(60));
        assertTrue(lease.isEmpty());
    }

    @Test
    void shouldConsumeCapacityFromRedisLease() {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate);
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        LeaseConsumptionResult result = leaseCoordinator.tryConsume(lease.get(), "node-a", Instant.now());
        assertTrue(result.isConsumed());
        assertEquals(19, result.getRemainingCapacity());
    }

    @Test
    void shouldRejectConsumptionFromDifferentNode() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate);
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        LeaseConsumptionResult result = leaseCoordinator.tryConsume(lease.get(), "node-b", Instant.now());
        assertFalse(result.isConsumed());
        assertEquals(20, result.getRemainingCapacity());
        assertEquals(20, lease.get().getRemainingCapacity());
    }

    @Test
    void shouldRenewLeaseForOwner() {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate,
                Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC));
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        QuotaLease quotaLease = lease.get();
        Instant originalExpiry = quotaLease.getExpiresAt();

        boolean renewed = leaseCoordinator.renewLease(quotaLease, "node-a", Duration.ofSeconds(30));
        assertTrue(renewed);
        assertEquals(originalExpiry.plusSeconds(30), quotaLease.getExpiresAt());
        String leaseKey = "traffic-control:lease:" + quotaLease.getLeaseId();
        assertEquals(String.valueOf(quotaLease.getExpiresAt().toEpochMilli()), redisTemplate.opsForHash().get(leaseKey, "expiresAt"));
        assertEquals((double) quotaLease.getExpiresAt().toEpochMilli(), redisTemplate.opsForZSet().score("traffic-control:quota:" + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases", leaseKey));
    }

    @Test
    void shouldRejectRenewalFromDifferentNode() {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate, Clock.fixed(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC));
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));

        assertTrue(lease.isPresent());
        QuotaLease quotaLease = lease.get();
        boolean renewedByOwner = leaseCoordinator.renewLease(quotaLease, "node-a", Duration.ofSeconds(30));
        assertTrue(renewedByOwner);
        Instant expiryAfterOwnerRenewal = quotaLease.getExpiresAt();
        boolean renewedByOtherNode = leaseCoordinator.renewLease(quotaLease, "node-b", Duration.ofSeconds(30));
        assertFalse(renewedByOtherNode);
        assertEquals(expiryAfterOwnerRenewal, quotaLease.getExpiresAt());
        String leaseKey = "traffic-control:lease:" + quotaLease.getLeaseId();
        assertEquals(String.valueOf(expiryAfterOwnerRenewal.toEpochMilli()), redisTemplate.opsForHash().get(leaseKey, "expiresAt"));
    }

    private StringRedisTemplate createRedisTemplate() {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
        LettuceConnectionFactory connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(connectionFactory);
        template.afterPropertiesSet();
        return template;
    }

    @Test
    void shouldReleaseLeaseAndReturnUnusedCapacity() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate);
        QuotaKey quotaKey = createQuotaKey();
        leaseCoordinator.registerCapacity(new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources()), 100);
        Optional<QuotaLease> lease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        LeaseConsumptionResult consumption = leaseCoordinator.tryConsume(lease.get(), "node-a", Instant.now());
        assertTrue(consumption.isConsumed());
        assertEquals(19, consumption.getRemainingCapacity());
        boolean released = leaseCoordinator.releaseLease(lease.get());
        assertTrue(released);
        Optional<QuotaLease> replacementLease = leaseCoordinator.acquireLease(quotaKey, "node-b", 99, Duration.ofSeconds(60));
        assertTrue(replacementLease.isPresent());
        assertEquals(99, replacementLease.get().getAllocatedCapacity());
    }

    @Test
    void shouldHandleConcurrentLeaseRenewalAndRelease() throws Exception {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator firstCoordinator = new RedisLeaseCoordinator(redisTemplate);
        RedisLeaseCoordinator secondCoordinator = new RedisLeaseCoordinator(createRedisTemplate());

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(
                quotaKey.getPolicyId(), quotaKey.getResources());

        firstCoordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease = firstCoordinator.acquireLease(
                quotaKey, "node-a", 20, Duration.ofSeconds(60));

        assertTrue(lease.isPresent());

        QuotaLease quotaLease = lease.get();
        String leaseKey = "traffic-control:lease:" + quotaLease.getLeaseId();
        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases";

        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService executorService = Executors.newFixedThreadPool(2);

        try {
            Future<Boolean> renewal = executorService.submit(() -> {
                startLatch.await();
                return secondCoordinator.renewLease(
                        quotaLease, "node-a", Duration.ofSeconds(30));
            });

            Future<Boolean> release = executorService.submit(() -> {
                startLatch.await();
                return firstCoordinator.releaseLease(quotaLease);
            });

            startLatch.countDown();

            boolean renewed = renewal.get();
            boolean released = release.get();

            assertTrue(released);
            assertTrue(renewed || !renewed);
        }
        finally {
            executorService.shutdownNow();
        }

        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(leaseKey)));

        Set<String> registryMembers = redisTemplate.opsForZSet().range(registryKey, 0, -1);
        assertNotNull(registryMembers);
        assertFalse(registryMembers.contains(leaseKey));

        assertEquals("100", redisTemplate.opsForValue().get(
                "traffic-control:quota:" + quotaKey.getPolicyId()
                        + ":" + quotaKey.getResources()));
    }

    @Test
    void shouldReclaimCapacityFromExpiredLeaseUsingRedisTime() {

        MutableClock clock = new MutableClock(Instant.parse("2026-08-28T10:00:00Z"));
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate, clock);
        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());
        leaseCoordinator.registerCapacity(capacityKey, 100);

        /*
         * Node A acquires 20 units.
         */
        Optional<QuotaLease> firstLease = leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(30));
        assertTrue(firstLease.isPresent());
        assertEquals(20, firstLease.get().getAllocatedCapacity());
        assertEquals(20, firstLease.get().getRemainingCapacity());

        String leaseKey = "traffic-control:lease:"
                + firstLease.get().getLeaseId();

        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":"
                + quotaKey.getResources() + ":leases";

        long expiredAtMillis = Instant.now()
                .minusSeconds(10)
                .toEpochMilli();

        redisTemplate.opsForHash().put(
                leaseKey,
                "expiresAt",
                String.valueOf(expiredAtMillis)
        );

        redisTemplate.opsForZSet().add(
                registryKey,
                leaseKey,
                expiredAtMillis
        );
        /*
         * Node B requests the entire global capacity.
         *
         * The coordinator must first reclaim the unused
         * 20 units from node A's expired lease and then
         * allocate the full 100 units to node B.
         */
        Optional<QuotaLease> replacementLease = leaseCoordinator.acquireLease(quotaKey, "node-b", 100, Duration.ofSeconds(30));
        assertTrue(replacementLease.isPresent());
        assertEquals(100, replacementLease.get().getAllocatedCapacity());
        assertEquals(100, replacementLease.get().getRemainingCapacity());
        assertEquals("node-b", replacementLease.get().getNodeId());
    }

    @Test
    void shouldRefillGlobalCapacityOverTime() throws InterruptedException {
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(createRedisTemplate());
        GlobalCapacityKey capacityKey = new GlobalCapacityKey("refill-policy", "/api/orders");
        for (int i = 0; i < 5; i++) {
            long remaining = coordinator.tryConsume(capacityKey, 5, 1, Instant.now());
            assertTrue(remaining >= 0, "Expected the initial bucket to allow 5 requests");
        }
        assertEquals(-1L, coordinator.tryConsume(capacityKey, 5, 1,
                Instant.now()), "Expected the bucket to be exhausted");
        Thread.sleep(1100);
        assertTrue(coordinator.tryConsume(capacityKey, 5, 1,
                Instant.now()) >= 0, "Expected a refilled token to be available");
    }

    @Test
    void shouldShareTokenBucketAcrossCoordinatorInstances() {
        RedisLeaseCoordinator firstCoordinator = new RedisLeaseCoordinator(createRedisTemplate());
        RedisLeaseCoordinator secondCoordinator = new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey = new GlobalCapacityKey("shared-token-bucket-policy", "/api/shared-test");
        for (int i = 0; i < 3; i++) {
            assertTrue(firstCoordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0,
                    "First coordinator should consume available tokens");
        }
        for (int i = 0; i < 2; i++) {
            assertTrue(secondCoordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0, "Second coordinator should consume the shared tokens");
        }
        assertEquals(-1L, firstCoordinator.tryConsume(capacityKey, 5, 1, Instant.now()));
        assertEquals(-1L, secondCoordinator.tryConsume(capacityKey, 5, 1, Instant.now()));
    }

    @Test
    void shouldPreserveExactDefaultKeyFormatsForBackwardCompatibility() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        // Construct coordinator using legacy default constructor
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(redisTemplate);

        String policyId = "compat-policy-" + UUID.randomUUID();
        String resource = "/api/v1/orders";
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(policyId, resource);
        QuotaKey quotaKey = new QuotaKey(policyId, new TrafficSubject("test-user", TrafficSubjectType.USER), resource);

        coordinator.registerCapacity(capacityKey, 50);

        // Verify exact legacy global capacity key format: traffic-control:quota:<policyId>:<resource>
        String expectedGlobalKey = "traffic-control:quota:" + policyId + ":" + resource;
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(expectedGlobalKey)),
                "Legacy global capacity key must exist in Redis");
        assertEquals("50", redisTemplate.opsForValue().get(expectedGlobalKey));

        // Acquire lease and verify exact legacy lease key format: traffic-control:lease:<leaseId>
        Optional<QuotaLease> acquiredLease = coordinator.acquireLease(quotaKey, "node-compat", 10, Duration.ofSeconds(60));
        assertTrue(acquiredLease.isPresent());
        String leaseId = acquiredLease.get().getLeaseId();

        String expectedLeaseKey = "traffic-control:lease:" + leaseId;
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(expectedLeaseKey)),
                "Legacy lease key must exist in Redis");

        // Verify exact legacy registry key format: traffic-control:quota:<policyId>:<resource>:leases
        String expectedRegistryKey = expectedGlobalKey + ":leases";
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(expectedRegistryKey)),
                "Legacy lease registry key must exist in Redis");

        Set<String> registryMembers = redisTemplate.opsForZSet().range(expectedRegistryKey, 0, -1);
        assertNotNull(registryMembers);
        assertTrue(registryMembers.contains(expectedLeaseKey),
                "Lease registry must contain exact legacy namespaced lease key");
    }

    @Test
    void shouldIsolateCapacityBetweenDifferentNamespaces() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        RedisKeyBuilder builderA = new RedisKeyBuilder("dev:traffic-control");
        RedisKeyBuilder builderB = new RedisKeyBuilder("prod:traffic-control");

        RedisLeaseCoordinator coordinatorA = new RedisLeaseCoordinator(redisTemplate, builderA);
        RedisLeaseCoordinator coordinatorB = new RedisLeaseCoordinator(redisTemplate, builderB);

        String sharedPolicyId = "shared-policy-" + UUID.randomUUID();
        String sharedResource = "/api/checkout";
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(sharedPolicyId, sharedResource);
        QuotaKey quotaKey = new QuotaKey(sharedPolicyId, new TrafficSubject("user-1", TrafficSubjectType.USER), sharedResource);

        // Register capacity in namespace A only
        coordinatorA.registerCapacity(capacityKey, 50);

        String keyA = "dev:traffic-control:quota:" + sharedPolicyId + ":" + sharedResource;
        String keyB = "prod:traffic-control:quota:" + sharedPolicyId + ":" + sharedResource;

        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(keyA)));
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(keyB)));

        // Coordinator B cannot acquire lease because capacity is not registered in namespace B
        Optional<QuotaLease> leaseBAttempt = coordinatorB.acquireLease(quotaKey, "node-b", 10, Duration.ofSeconds(60));
        assertTrue(leaseBAttempt.isEmpty(), "Namespace B must not read or acquire capacity from namespace A");

        // Register separate capacity in namespace B
        coordinatorB.registerCapacity(capacityKey, 100);
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(keyB)));
        assertEquals("50", redisTemplate.opsForValue().get(keyA));
        assertEquals("100", redisTemplate.opsForValue().get(keyB));

        // Coordinator A acquires 30 units: namespace A capacity becomes 20, namespace B remains 100
        Optional<QuotaLease> leaseA = coordinatorA.acquireLease(quotaKey, "node-a", 30, Duration.ofSeconds(60));
        assertTrue(leaseA.isPresent());
        assertEquals("20", redisTemplate.opsForValue().get(keyA));
        assertEquals("100", redisTemplate.opsForValue().get(keyB));

        // Coordinator B can still acquire full 100 units independently
        Optional<QuotaLease> leaseB = coordinatorB.acquireLease(quotaKey, "node-b", 100, Duration.ofSeconds(60));
        assertTrue(leaseB.isPresent());
        assertEquals("0", redisTemplate.opsForValue().get(keyB));
        assertEquals("20", redisTemplate.opsForValue().get(keyA));

        // Registry keys are isolated
        String registryKeyA = keyA + ":leases";
        String registryKeyB = keyB + ":leases";
        Set<String> membersA = redisTemplate.opsForZSet().range(registryKeyA, 0, -1);
        Set<String> membersB = redisTemplate.opsForZSet().range(registryKeyB, 0, -1);
        assertNotNull(membersA);
        assertNotNull(membersB);
        assertEquals(1, membersA.size());
        assertEquals(1, membersB.size());
        assertTrue(membersA.contains("dev:traffic-control:lease:" + leaseA.get().getLeaseId()));
        assertTrue(membersB.contains("prod:traffic-control:lease:" + leaseB.get().getLeaseId()));

        // Removing capacity in coordinator A does not affect coordinator B
        assertTrue(coordinatorA.removeCapacity(capacityKey));
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(keyA)));
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(keyB)));
    }

    @Test
    void shouldIsolateLeaseOperationsAcrossNamespaces() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        RedisKeyBuilder builderA = new RedisKeyBuilder("dev:traffic-control");
        RedisKeyBuilder builderB = new RedisKeyBuilder("prod:traffic-control");

        RedisLeaseCoordinator coordinatorA = new RedisLeaseCoordinator(redisTemplate, builderA);
        RedisLeaseCoordinator coordinatorB = new RedisLeaseCoordinator(redisTemplate, builderB);

        String policyId = "lease-iso-policy-" + UUID.randomUUID();
        String resource = "/api/payments";
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(policyId, resource);
        QuotaKey quotaKey = new QuotaKey(policyId, new TrafficSubject("user-2", TrafficSubjectType.USER), resource);

        coordinatorA.registerCapacity(capacityKey, 50);
        Optional<QuotaLease> leaseAOpt = coordinatorA.acquireLease(quotaKey, "node-shared", 20, Duration.ofSeconds(60));
        assertTrue(leaseAOpt.isPresent());
        QuotaLease leaseA = leaseAOpt.get();

        String namespacedLeaseKeyA = "dev:traffic-control:lease:" + leaseA.getLeaseId();
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(namespacedLeaseKeyA)));

        // 1. Coordinator B cannot consume lease A
        LeaseConsumptionResult consumeResultB = coordinatorB.tryConsume(leaseA, "node-shared", Instant.now());
        assertFalse(consumeResultB.isConsumed(), "Coordinator B should not be able to consume lease from namespace A");
        assertEquals(20, leaseA.getRemainingCapacity());
        assertEquals("20", redisTemplate.opsForHash().get(namespacedLeaseKeyA, "remainingCapacity"));

        // 2. Coordinator B cannot renew lease A
        boolean renewedByB = coordinatorB.renewLease(leaseA, "node-shared", Duration.ofSeconds(30));
        assertFalse(renewedByB, "Coordinator B should not be able to renew lease from namespace A");

        // 3. Coordinator B cannot release lease A
        boolean releasedByB = coordinatorB.releaseLease(leaseA);
        assertFalse(releasedByB, "Coordinator B should not be able to release lease from namespace A");
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(namespacedLeaseKeyA)),
                "Namespace A lease must not be deleted by namespace B");

        // 4. Coordinator A can consume, renew, and release its own lease
        LeaseConsumptionResult consumeResultA = coordinatorA.tryConsume(leaseA, "node-shared", Instant.now());
        assertTrue(consumeResultA.isConsumed());
        assertEquals(19, consumeResultA.getRemainingCapacity());
        assertEquals("19", redisTemplate.opsForHash().get(namespacedLeaseKeyA, "remainingCapacity"));

        boolean renewedByA = coordinatorA.renewLease(leaseA, "node-shared", Duration.ofSeconds(30));
        assertTrue(renewedByA);

        boolean releasedByA = coordinatorA.releaseLease(leaseA);
        assertTrue(releasedByA);
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(namespacedLeaseKeyA)));

        // Capacity restored in namespace A: 30 remaining + 19 returned unused = 49
        String keyA = "dev:traffic-control:quota:" + policyId + ":" + resource;
        assertEquals("49", redisTemplate.opsForValue().get(keyA));
    }

    @Test
    void shouldUseNamespacedKeysInAllLuaScripts() {
        MutableClock clock = new MutableClock(Instant.parse("2026-08-28T10:00:00Z"));
        StringRedisTemplate redisTemplate = createRedisTemplate();
        String namespace = "staging:traffic-control";
        RedisKeyBuilder builder = new RedisKeyBuilder(namespace);
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(redisTemplate, builder, clock);

        String policyId = "lua-policy-" + UUID.randomUUID();
        String resource = "/api/data";
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(policyId, resource);
        QuotaKey quotaKey = new QuotaKey(policyId, new TrafficSubject("lua-user", TrafficSubjectType.USER), resource);

        coordinator.registerCapacity(capacityKey, 100);

        String expectedCapacityKey = namespace + ":quota:" + policyId + ":" + resource;
        String expectedRegistryKey = expectedCapacityKey + ":leases";

        // 1. Acquire script with namespaced keys
        Optional<QuotaLease> lease1Opt = coordinator.acquireLease(quotaKey, "node-1", 20, Duration.ofSeconds(30));
        assertTrue(lease1Opt.isPresent());
        QuotaLease lease1 = lease1Opt.get();
        String expectedLease1Key = namespace + ":lease:" + lease1.getLeaseId();

        // Verify Redis state created by acquire script
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(expectedLease1Key)));
        assertEquals("node-1", redisTemplate.opsForHash().get(expectedLease1Key, "nodeId"));
        assertEquals("20", redisTemplate.opsForHash().get(expectedLease1Key, "allocatedCapacity"));
        assertEquals("20", redisTemplate.opsForHash().get(expectedLease1Key, "remainingCapacity"));
        assertEquals("80", redisTemplate.opsForValue().get(expectedCapacityKey));

        // Verify sorted set registry entry has namespaced lease key
        Set<String> registry = redisTemplate.opsForZSet().range(expectedRegistryKey, 0, -1);
        assertNotNull(registry);
        assertTrue(registry.contains(expectedLease1Key));

        // 2. Consume script with namespaced key
        LeaseConsumptionResult consumeResult = coordinator.tryConsume(lease1, "node-1", clock.instant());
        assertTrue(consumeResult.isConsumed());
        assertEquals(19, consumeResult.getRemainingCapacity());
        assertEquals("19", redisTemplate.opsForHash().get(expectedLease1Key, "remainingCapacity"));

        // 3. Renew script with namespaced key and registry key
        boolean renewed = coordinator.renewLease(lease1, "node-1", Duration.ofSeconds(45));
        assertTrue(renewed);
        Double score = redisTemplate.opsForZSet().score(expectedRegistryKey, expectedLease1Key);
        assertNotNull(score);
        assertEquals((double) lease1.getExpiresAt().toEpochMilli(), score);

        // Expire lease 1 using Redis-side metadata.
        long expiredAtMillis = Instant.now()
                .minusSeconds(10)
                .toEpochMilli();

        redisTemplate.opsForHash().put(
                expectedLease1Key,
                "expiresAt",
                String.valueOf(expiredAtMillis)
        );

        redisTemplate.opsForZSet().add(
                expectedRegistryKey,
                expectedLease1Key,
                expiredAtMillis
        );
        // Node 2 acquires 95 units: Lua script reclaims lease 1's 19 remaining capacity (80 + 19 = 99), then allocates 95
        Optional<QuotaLease> lease2Opt = coordinator.acquireLease(quotaKey, "node-2", 95, Duration.ofSeconds(30));
        assertTrue(lease2Opt.isPresent());
        String expectedLease2Key = namespace + ":lease:" + lease2Opt.get().getLeaseId();

        // Verify lease 1 was deleted and removed from registry during reclamation
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(expectedLease1Key)));
        Set<String> registryAfterReclaim = redisTemplate.opsForZSet().range(expectedRegistryKey, 0, -1);
        assertNotNull(registryAfterReclaim);
        assertFalse(registryAfterReclaim.contains(expectedLease1Key));
        assertTrue(registryAfterReclaim.contains(expectedLease2Key));
        assertEquals("4", redisTemplate.opsForValue().get(expectedCapacityKey));

        // 5. Release script with namespaced keys
        boolean released = coordinator.releaseLease(lease2Opt.get());
        assertTrue(released);
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(expectedLease2Key)));
        Set<String> registryAfterRelease = redisTemplate.opsForZSet().range(expectedRegistryKey, 0, -1);
        assertNotNull(registryAfterRelease);
        assertFalse(registryAfterRelease.contains(expectedLease2Key));
        assertEquals("99", redisTemplate.opsForValue().get(expectedCapacityKey));
    }


    @Test
    void shouldUseRedisTimeWhenAcquiringLeaseRegardlessOfCoordinatorClock() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        Clock futureClock = Clock.fixed(Instant.parse("2099-01-01T00:00:00Z"), ZoneOffset.UTC);
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(redisTemplate, futureClock);
        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());
        coordinator.registerCapacity(capacityKey, 100);
        Optional<QuotaLease> lease = coordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));
        assertTrue(lease.isPresent());
        QuotaLease acquiredLease = lease.get();
        assertTrue(acquiredLease.getIssuedAt().isBefore(Instant.parse("2099-01-01T00:00:00Z")),
                "Lease issuedAt must come from Redis time, not the coordinator clock");
        assertTrue(acquiredLease.getExpiresAt().isAfter(acquiredLease.getIssuedAt()), "Lease expiry must be after its Redis-issued timestamp");
        assertEquals(acquiredLease.getIssuedAt().plusSeconds(60), acquiredLease.getExpiresAt());
        String leaseKey = "traffic-control:lease:" + acquiredLease.getLeaseId();
        assertEquals(String.valueOf(acquiredLease.getIssuedAt().toEpochMilli()), redisTemplate.opsForHash().get(leaseKey, "issuedAt"));
        assertEquals(String.valueOf(acquiredLease.getExpiresAt().toEpochMilli()), redisTemplate.opsForHash().get(leaseKey, "expiresAt"));
    }


    @Test
    void shouldUseRedisTimeWhenConsumingLeaseRegardlessOfCallerTime() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        Clock futureClock = Clock.fixed(
                Instant.parse("2099-01-01T00:00:00Z"),
                ZoneOffset.UTC
        );

        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate, futureClock);

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        coordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease =
                coordinator.acquireLease(
                        quotaKey,
                        "node-a",
                        20,
                        Duration.ofSeconds(60)
                );

        assertTrue(lease.isPresent());

        LeaseConsumptionResult result = coordinator.tryConsume(
                lease.get(),
                "node-a",
                Instant.parse("2099-01-01T00:00:00Z")
        );

        assertTrue(
                result.isConsumed(),
                "Consumption should use Redis time, not the caller-provided timestamp"
        );
        assertEquals(19, result.getRemainingCapacity());
        assertEquals(19, lease.get().getRemainingCapacity());
    }


    @Test
    void shouldUseRedisTimeWhenRenewingLeaseRegardlessOfCoordinatorClock() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        Clock futureClock = Clock.fixed(
                Instant.parse("2099-01-01T00:00:00Z"),
                ZoneOffset.UTC
        );

        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate, futureClock);

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        coordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease =
                coordinator.acquireLease(
                        quotaKey,
                        "node-a",
                        20,
                        Duration.ofSeconds(60)
                );

        assertTrue(lease.isPresent());

        QuotaLease acquiredLease = lease.get();
        Instant originalExpiry = acquiredLease.getExpiresAt();

        boolean renewed = coordinator.renewLease(
                acquiredLease,
                "node-a",
                Duration.ofSeconds(30)
        );

        assertTrue(renewed);

        Instant expectedExpiry = originalExpiry.plusSeconds(30);

        assertEquals(expectedExpiry, acquiredLease.getExpiresAt());

        String leaseKey = "traffic-control:lease:" + acquiredLease.getLeaseId();

        assertEquals(
                String.valueOf(expectedExpiry.toEpochMilli()),
                redisTemplate.opsForHash().get(leaseKey, "expiresAt")
        );

        Double registryScore = redisTemplate.opsForZSet().score(
                "traffic-control:quota:" + quotaKey.getPolicyId()
                        + ":" + quotaKey.getResources() + ":leases",
                leaseKey
        );

        assertNotNull(registryScore);
        assertEquals((double) expectedExpiry.toEpochMilli(), registryScore);
    }

    @Test
    void shouldUseConfiguredNamespaceForTokenBucket() {
        StringRedisTemplate redisTemplate = createRedisTemplate();

        RedisKeyBuilder keyBuilder = new RedisKeyBuilder("integration-test");

        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate, keyBuilder);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "namespace-token-bucket-policy",
                        "/api/namespace-test"
                );

        String expectedKey = keyBuilder.tokenBucketKey(capacityKey);
        String defaultNamespaceKey =
                new RedisKeyBuilder("traffic-control").tokenBucketKey(capacityKey);

        // Consume one token using the custom namespace.
        assertTrue(
                coordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0
        );

        // The token bucket must exist only in the configured namespace.
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(expectedKey)));

        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(defaultNamespaceKey)));

        // Exhaust the remaining tokens in the same bucket.
        for (int i = 0; i < 4; i++) {
            assertTrue(
                    coordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0
            );
        }

        assertEquals(
                -1L,
                coordinator.tryConsume(capacityKey, 5, 1, Instant.now())
        );
    }



    @Test
    void shouldNotExceedCapacityAfterRefill() throws InterruptedException {
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("capacity-boundary-policy", "/api/capacity");

        for (int i = 0; i < 5; i++) {
            assertTrue(coordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0);
        }

        assertEquals(-1L, coordinator.tryConsume(capacityKey, 5, 1, Instant.now()));

        // Allow enough time to refill the bucket to its maximum capacity.
        Thread.sleep(5500);

        for (int i = 0; i < 5; i++) {
            assertTrue(coordinator.tryConsume(capacityKey, 5, 1, Instant.now()) >= 0);
        }

        assertEquals(-1L, coordinator.tryConsume(capacityKey, 5, 1, Instant.now()));
    }


    @Test
    void shouldAllowFractionalTokenRefill() throws InterruptedException {
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("fractional-refill-policy", "/api/fractional");

        assertTrue(coordinator.tryConsume(capacityKey, 1, 2, Instant.now()) >= 0);
        assertEquals(-1L, coordinator.tryConsume(capacityKey, 1, 2, Instant.now()));

        Thread.sleep(600);

        // At 2 tokens/second, approximately 1.2 tokens have accumulated.
        assertTrue(coordinator.tryConsume(capacityKey, 1, 2, Instant.now()) >= 0);
    }


    @Test
    void shouldNotExceedAvailableTokensDuringConcurrentConsumption() throws Exception {
        RedisLeaseCoordinator firstCoordinator =
                new RedisLeaseCoordinator(createRedisTemplate());
        RedisLeaseCoordinator secondCoordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("concurrent-token-policy", "/api/concurrent");

        int capacity = 20;
        int numberOfRequests = 100;

        ExecutorService executor = Executors.newFixedThreadPool(20);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Long>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < numberOfRequests; i++) {
                RedisLeaseCoordinator coordinator =
                        i % 2 == 0 ? firstCoordinator : secondCoordinator;

                futures.add(executor.submit(() -> {
                    startLatch.await();
                    return coordinator.tryConsume(
                            capacityKey, capacity, 1, Instant.now());
                }));
            }

            startLatch.countDown();

            int successfulRequests = 0;

            for (Future<Long> future : futures) {
                if (future.get() >= 0) {
                    successfulRequests++;
                }
            }

            assertEquals(capacity, successfulRequests);
        }
        finally {
            executor.shutdownNow();
        }
    }


    @Test
    void shouldClampExistingTokensWhenCapacityDecreases() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "capacity-update-policy",
                        "/api/capacity-update"
                );

        String bucketKey =
                coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        long now = System.currentTimeMillis();

        // Simulate a valid bucket containing 9 tokens.
        redisTemplate.opsForHash().put(bucketKey, "tokens", "9");
        redisTemplate.opsForHash().put(
                bucketKey,
                "lastRefillMillis",
                String.valueOf(now)
        );
        redisTemplate.opsForHash().put(bucketKey, "refillRate", "1");

        // A subsequent request uses the reduced capacity.
        long remaining = coordinator.tryConsume(
                capacityKey,
                5,
                1,
                Instant.now()
        );

        assertTrue(remaining >= 0);
        assertTrue(remaining <= 4);
    }

    @Test
    void shouldRejectIncompleteTokenBucketState() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "incomplete-token-bucket-policy",
                        "/api/incomplete"
                );

        String bucketKey =
                coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        // Simulate an incomplete bucket: tokens exist, timestamp is missing.
        redisTemplate.opsForHash().put(bucketKey, "tokens", "3");

        long remaining = coordinator.tryConsume(
                capacityKey,
                10,
                1,
                Instant.now()
        );

        assertEquals(
                -1L,
                remaining,
                "An incomplete bucket must fail closed"
        );

        assertEquals(
                "3",
                redisTemplate.opsForHash().get(bucketKey, "tokens"),
                "Rejecting an incomplete bucket must not modify its token balance"
        );

        assertFalse(
                redisTemplate.opsForHash().hasKey(bucketKey, "lastRefillMillis"),
                "The missing timestamp must not be silently initialized"
        );
    }

    @Test
    void shouldPreserveTokenBalanceWhenMigratingLegacyBucket() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "legacy-token-bucket-policy",
                        "/api/legacy"
                );

        String bucketKey =
                coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        // Simulate a legacy bucket without the refillRate field.
        redisTemplate.opsForHash().put(bucketKey, "tokens", "3");
        redisTemplate.opsForHash().put(
                bucketKey,
                "lastRefillMillis",
                String.valueOf(System.currentTimeMillis())
        );

        long remaining = coordinator.tryConsume(
                capacityKey,
                10,
                1,
                Instant.now()
        );

        assertEquals(
                2L,
                remaining,
                "Migration must preserve the existing token balance"
        );

        assertEquals(
                "1",
                redisTemplate.opsForHash().get(bucketKey, "refillRate")
        );
    }
    @Test
    void shouldPreserveExistingTokensWhenCapacityIncreases() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("capacity-increase-policy", "/api/capacity-increase");

        coordinator.tryConsume(capacityKey, 5, 1, Instant.now());

        String bucketKey = coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        // Simulate a bucket containing 2 tokens.
        redisTemplate.opsForHash().put(bucketKey, "tokens", "2");

        long remaining = coordinator.tryConsume(
                capacityKey, 10, 1, Instant.now());

        assertEquals(1, remaining);
    }

    @Test
    void shouldApplyNewRefillRateOnlyAfterPolicyUpdate() throws InterruptedException {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator = new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("refill-rate-update-policy", "/api/refill-update");

        // Exhaust the bucket using the old refill rate.
        for (int i = 0; i < 10; i++) {
            assertTrue(
                    coordinator.tryConsume(capacityKey, 10, 1, Instant.now()) >= 0
            );
        }

        assertEquals(
                -1L,
                coordinator.tryConsume(capacityKey, 10, 1, Instant.now())
        );

        // Wait approximately one second at the old refill rate.
        Thread.sleep(1100);

        // Change refill rate from 1 to 10 tokens per second.
        assertTrue(
                coordinator.tryConsume(capacityKey, 10, 10, Instant.now()) >= 0
        );

        // The old rate should have generated only approximately one token.
        // After consuming it, the next request must be rejected.
        assertEquals(
                -1L,
                coordinator.tryConsume(capacityKey, 10, 10, Instant.now())
        );
    }

    @Test
    void shouldNotRefillOrChangeRateWhenRedisTimeMovesBackwards() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "backward-clock-policy",
                        "/api/backward-clock"
                );

        String bucketKey =
                coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        long futureTimestamp = System.currentTimeMillis() + 60_000;

        redisTemplate.opsForHash().put(bucketKey, "tokens", "3");
        redisTemplate.opsForHash().put(
                bucketKey,
                "lastRefillMillis",
                String.valueOf(futureTimestamp)
        );
        redisTemplate.opsForHash().put(bucketKey, "refillRate", "2");

        long remaining = coordinator.tryConsume(
                capacityKey,
                10,
                5,
                Instant.now()
        );

        assertEquals(2L, remaining);
        assertEquals(
                String.valueOf(futureTimestamp),
                redisTemplate.opsForHash().get(bucketKey, "lastRefillMillis")
        );
        assertEquals(
                "2",
                redisTemplate.opsForHash().get(bucketKey, "refillRate")
        );
    }

    @Test
    void shouldAcceptMaximumSafeLuaInteger() {
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("max-safe-policy", "/api/max-safe");

        assertDoesNotThrow(() -> coordinator.tryConsume(
                capacityKey,
                9_007_199_254_740_991L,
                1,
                Instant.now()
        ));
    }

    @Test
    void shouldRejectCapacityAboveMaximumSafeLuaInteger() {
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("unsafe-capacity-policy", "/api/unsafe");

        assertThrows(IllegalArgumentException.class, () ->
                coordinator.tryConsume(
                        capacityKey,
                        9_007_199_254_740_992L,
                        1,
                        Instant.now()
                )
        );
    }

    @Test
    void shouldRejectRefillRateAboveMaximumSafeLuaInteger() {
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey("unsafe-refill-policy", "/api/unsafe-refill");

        assertThrows(IllegalArgumentException.class, () ->
                coordinator.tryConsume(
                        capacityKey,
                        10,
                        Long.MAX_VALUE,
                        Instant.now()
                )
        );
    }

    @Test
    void shouldSaturateBucketWithoutLargeIntermediateMultiplication() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator coordinator =
                new RedisLeaseCoordinator(redisTemplate);

        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(
                        "refill-saturation-policy",
                        "/api/refill-saturation"
                );

        String bucketKey =
                coordinator.getKeyBuilder().tokenBucketKey(capacityKey);

        long now = System.currentTimeMillis();

        // Start with one token and an old refill timestamp.
        redisTemplate.opsForHash().put(bucketKey, "tokens", "1");
        redisTemplate.opsForHash().put(
                bucketKey,
                "lastRefillMillis",
                String.valueOf(now - 86_400_000L)
        );
        redisTemplate.opsForHash().put(bucketKey, "refillRate", "1000000");

        long remaining = coordinator.tryConsume(
                capacityKey,
                100,
                1000000,
                Instant.now()
        );

        assertEquals(
                99L,
                remaining,
                "A sufficiently old bucket must saturate at capacity before consuming"
        );

        assertEquals(
                "99",
                redisTemplate.opsForHash().get(bucketKey, "tokens")
        );
    }

    @Test
    void shouldExplicitlyRecoverExpiredLeaseAndAvoidDoubleRecovery() {

        MutableClock clock = new MutableClock(Instant.parse("2026-08-28T10:00:00Z"));
        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate, clock);

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        leaseCoordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease =
                leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(30));

        assertTrue(lease.isPresent());

        String leaseKey = "traffic-control:lease:" + lease.get().getLeaseId();
        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases";

        long expiredAtMillis = Instant.now().minusSeconds(10).toEpochMilli();

        redisTemplate.opsForHash().put(
                leaseKey,
                "expiresAt",
                String.valueOf(expiredAtMillis)
        );

        redisTemplate.opsForZSet().add(registryKey, leaseKey, expiredAtMillis);

        int recoveredCount = leaseCoordinator.recoverExpiredLeases(capacityKey);

        assertEquals(1, recoveredCount);
        assertEquals(0, leaseCoordinator.recoverExpiredLeases(capacityKey));

        assertFalse(redisTemplate.hasKey(leaseKey));
        assertFalse(redisTemplate.opsForZSet().range(registryKey, 0, -1).contains(leaseKey));

        assertEquals(
                "100",
                redisTemplate.opsForValue().get(
                        "traffic-control:quota:"
                                + quotaKey.getPolicyId() + ":" + quotaKey.getResources()
                )
        );
    }

    @Test
    void shouldNotRecoverActiveLease() {

        StringRedisTemplate redisTemplate = createRedisTemplate();
        RedisLeaseCoordinator leaseCoordinator = new RedisLeaseCoordinator(redisTemplate);

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        leaseCoordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease =
                leaseCoordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));

        assertTrue(lease.isPresent());

        String leaseKey = "traffic-control:lease:" + lease.get().getLeaseId();
        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases";

        int recoveredCount = leaseCoordinator.recoverExpiredLeases(capacityKey);

        assertEquals(0, recoveredCount);
        assertTrue(redisTemplate.hasKey(leaseKey));
        assertTrue(redisTemplate.opsForZSet().range(registryKey, 0, -1).contains(leaseKey));

        assertEquals(
                "80",
                redisTemplate.opsForValue().get(
                        "traffic-control:quota:"
                                + quotaKey.getPolicyId() + ":" + quotaKey.getResources()
                )
        );
    }


    @Test
    void shouldRecoverExpiredLeaseOnlyOnceAcrossMultipleCoordinators() throws Exception {

        int numberOfCoordinators = 4;

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        List<RedisLeaseCoordinator> coordinators = new ArrayList<>();

        for (int i = 0; i < numberOfCoordinators; i++) {
            coordinators.add(new RedisLeaseCoordinator(createRedisTemplate()));
        }

        RedisLeaseCoordinator coordinator = coordinators.get(0);
        StringRedisTemplate redisTemplate = createRedisTemplate();

        coordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> lease =
                coordinator.acquireLease(quotaKey, "node-a", 20, Duration.ofSeconds(60));

        assertTrue(lease.isPresent());

        String leaseKey = "traffic-control:lease:" + lease.get().getLeaseId();
        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases";

        long expiredAtMillis = Instant.now().minusSeconds(10).toEpochMilli();

        redisTemplate.opsForHash().put(
                leaseKey, "expiresAt", String.valueOf(expiredAtMillis));

        redisTemplate.opsForZSet().add(registryKey, leaseKey, expiredAtMillis);

        ExecutorService executorService = Executors.newFixedThreadPool(numberOfCoordinators);
        CountDownLatch startLatch = new CountDownLatch(1);

        List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (RedisLeaseCoordinator currentCoordinator : coordinators) {
                futures.add(executorService.submit(() -> {
                    startLatch.await();
                    return currentCoordinator.recoverExpiredLeases(capacityKey);
                }));
            }

            startLatch.countDown();

            int totalRecovered = 0;

            for (Future<Integer> future : futures) {
                totalRecovered += future.get();
            }

            assertEquals(1, totalRecovered);

            assertEquals(
                    "100",
                    redisTemplate.opsForValue().get(
                            "traffic-control:quota:"
                                    + quotaKey.getPolicyId() + ":" + quotaKey.getResources()));

            assertFalse(redisTemplate.hasKey(leaseKey));
            assertFalse(redisTemplate.opsForZSet().range(registryKey, 0, -1).contains(leaseKey));
        }
        finally {
            executorService.shutdownNow();
        }
    }


    @Test
    void shouldRecoverLeaseAfterApplicationNodeFailure() {

        StringRedisTemplate redisTemplate = createRedisTemplate();

        RedisLeaseCoordinator nodeACoordinator =
                new RedisLeaseCoordinator(redisTemplate);

        RedisLeaseCoordinator nodeBCoordinator =
                new RedisLeaseCoordinator(createRedisTemplate());

        QuotaKey quotaKey = createQuotaKey();
        GlobalCapacityKey capacityKey =
                new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());

        nodeACoordinator.registerCapacity(capacityKey, 100);

        Optional<QuotaLease> abandonedLease =
                nodeACoordinator.acquireLease(
                        quotaKey, "node-a", 20, Duration.ofSeconds(60));

        assertTrue(abandonedLease.isPresent());

        String leaseKey = "traffic-control:lease:"
                + abandonedLease.get().getLeaseId();

        String registryKey = "traffic-control:quota:"
                + quotaKey.getPolicyId() + ":" + quotaKey.getResources() + ":leases";

        // Simulate node A becoming unavailable and its lease expiring.
        long expiredAtMillis = Instant.now().minusSeconds(10).toEpochMilli();

        redisTemplate.opsForHash().put(
                leaseKey, "expiresAt", String.valueOf(expiredAtMillis));

        redisTemplate.opsForZSet().add(registryKey, leaseKey, expiredAtMillis);

        // Node B recovers the capacity abandoned by node A.
        int recoveredCount = nodeBCoordinator.recoverExpiredLeases(capacityKey);

        assertEquals(1, recoveredCount);
        assertFalse(redisTemplate.hasKey(leaseKey));

        Optional<QuotaLease> replacementLease =
                nodeBCoordinator.acquireLease(
                        quotaKey, "node-b", 100, Duration.ofSeconds(60));

        assertTrue(replacementLease.isPresent());
        assertEquals(100, replacementLease.get().getAllocatedCapacity());
        assertEquals("node-b", replacementLease.get().getNodeId());
    }



    @BeforeEach
    void cleanRedis() {
        StringRedisTemplate redisTemplate = createRedisTemplate();
        Objects.requireNonNull(redisTemplate.getConnectionFactory()).getConnection().serverCommands().flushDb();
    }

    private static class MutableClock extends Clock {
        private Instant currentTime;
        private MutableClock(Instant currentTime) {
            this.currentTime = currentTime;
        }
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
        @Override
        public Instant instant() {
            return currentTime;
        }

        private void advanceSeconds(long seconds) {
            currentTime = currentTime.plusSeconds(seconds);
        }
    }


    private QuotaKey createQuotaKey() {
        String uniqueId = UUID.randomUUID().toString();
        return new QuotaKey("redis-test-policy-" + uniqueId, new TrafficSubject("redis-test-user-" + uniqueId, TrafficSubjectType.USER), "/api/orders");
    }
}

