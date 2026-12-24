package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest
class RedisPolicyStoreIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine")
                    .withExposedPorts(6379);

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisKeyBuilder redisKeyBuilder;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add(
                "spring.data.redis.port",
                () -> REDIS.getMappedPort(6379)
        );
    }

    @BeforeEach
    void cleanRedis() {
        redisTemplate.delete(redisKeyBuilder.defaultPolicyKey());
        redisTemplate.delete(redisKeyBuilder.resourceIndexKey());
        redisTemplate.delete(redisKeyBuilder.globalPolicyKey());

        var userKeys = redisTemplate.keys(
                redisKeyBuilder.getNamespace() + ":policies:user:*"
        );

        if (userKeys != null && !userKeys.isEmpty()) {
            redisTemplate.delete(userKeys);
        }

        var scopedResourceKeys = redisTemplate.keys(
                redisKeyBuilder.getNamespace() + ":policies:scoped-resource:*"
        );

        if (scopedResourceKeys != null && !scopedResourceKeys.isEmpty()) {
            redisTemplate.delete(scopedResourceKeys);
        }

        var tenantKeys = redisTemplate.keys(
                redisKeyBuilder.getNamespace() + ":policies:tenant:*"
        );

        if (tenantKeys != null && !tenantKeys.isEmpty()) {
            redisTemplate.delete(tenantKeys);
        }

        var keys = redisTemplate.keys(
                redisKeyBuilder.getNamespace() + ":policies:resource:*"
        );

        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }

        keys = redisTemplate.keys(
                redisKeyBuilder.getNamespace() + ":policies:subject:*"
        );

        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    @Test
    void shouldPersistResourcePolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String resource = "/api/orders/" + UUID.randomUUID();

        TrafficPolicy policy = new TrafficPolicy(
                "policy-" + UUID.randomUUID(),
                "Orders Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                Instant.parse("2026-01-01T10:00:00Z")
        );

        firstStore.registerPolicy(resource, policy);

        TrafficPolicy storedPolicy = secondStore.findPolicy(resource)
                .orElseThrow(() -> new AssertionError(
                        "Expected the resource policy to be persisted"
                ));

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getName(), storedPolicy.getName());
        assertEquals(policy.getType(), storedPolicy.getType());
        assertEquals(policy.getStatus(), storedPolicy.getStatus());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
        assertEquals(policy.getRefillRate(), storedPolicy.getRefillRate());
        assertEquals(policy.getWindowDuration(), storedPolicy.getWindowDuration());
        assertEquals(policy.getCreatedAt(), storedPolicy.getCreatedAt());
    }

    @Test
    void shouldPersistDefaultPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficPolicy policy = new TrafficPolicy(
                "default-" + UUID.randomUUID(),
                "Default Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.parse("2026-01-01T12:00:00Z")
        );

        firstStore.setDefaultPolicy(policy);

        TrafficPolicy storedPolicy = secondStore.findDefaultPolicy()
                .orElseThrow(() -> new AssertionError(
                        "Expected the default policy to be persisted"
                ));

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getName(), storedPolicy.getName());
        assertEquals(policy.getType(), storedPolicy.getType());
        assertEquals(policy.getStatus(), storedPolicy.getStatus());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
        assertEquals(policy.getRefillRate(), storedPolicy.getRefillRate());
        assertEquals(policy.getWindowDuration(), storedPolicy.getWindowDuration());
        assertEquals(policy.getCreatedAt(), storedPolicy.getCreatedAt());
    }

    @Test
    void shouldPreserveExistingDefaultPolicyDuringInitialization() {
        RedisPolicyStore store = new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficPolicy existingPolicy = new TrafficPolicy(
                "existing-" + UUID.randomUUID(),
                "Existing Default Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                150,
                15,
                Instant.parse("2026-01-01T08:00:00Z")
        );

        TrafficPolicy initialPolicy = new TrafficPolicy(
                "initial-" + UUID.randomUUID(),
                "Initial Default Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.parse("2026-01-01T09:00:00Z")
        );

        store.setDefaultPolicy(existingPolicy);
        store.initializeDefaultPolicy(initialPolicy);

        TrafficPolicy storedPolicy = store.findDefaultPolicy()
                .orElseThrow(() -> new AssertionError(
                        "Expected the default policy to exist"
                ));

        assertEquals(
                existingPolicy.getPolicyId(),
                storedPolicy.getPolicyId()
        );
        assertEquals(
                existingPolicy.getName(),
                storedPolicy.getName()
        );
        assertEquals(
                existingPolicy.getCapacity(),
                storedPolicy.getCapacity()
        );
    }

    @Test
    void shouldPersistSubjectSpecificPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore = new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficSubject originalSubject = new TrafficSubject(
                "user-" + UUID.randomUUID(),
                TrafficSubjectType.USER
        );

        TrafficSubject equivalentSubject = new TrafficSubject(
                originalSubject.getSubjectId(),
                originalSubject.getType()
        );

        String resource = "/api/payments";

        TrafficPolicy policy = new TrafficPolicy(
                "subject-" + UUID.randomUUID(),
                "User Payment Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                50,
                5,
                Instant.parse("2026-01-01T11:00:00Z")
        );

        firstStore.registerPolicy(originalSubject, resource, policy);

        TrafficPolicy storedPolicy = secondStore
                .findPolicy(equivalentSubject, resource)
                .orElseThrow(() -> new AssertionError(
                        "Expected the subject-specific policy to be persisted"
                ));

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getName(), storedPolicy.getName());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
        assertEquals(policy.getRefillRate(), storedPolicy.getRefillRate());
    }

    @Test
    void shouldListRegisteredResourcePolicies() {
        RedisPolicyStore store = new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String resource = "/api/products/" + UUID.randomUUID();

        TrafficPolicy policy = new TrafficPolicy(
                "list-" + UUID.randomUUID(),
                "Products Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                300,
                30,
                Instant.parse("2026-01-01T13:00:00Z")
        );

        store.registerPolicy(resource, policy);

        PolicyRegistration registration = store.findAllPolicies()
                .stream()
                .filter(item -> item.resource().equals(resource))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Expected the registered resource policy to be listed"
                ));

        assertEquals(resource, registration.resource());
        assertEquals(policy.getPolicyId(), registration.policy().getPolicyId());
    }

    @Test
    void shouldIsolatePoliciesUsingConfiguredRedisNamespace() {
        RedisKeyBuilder customKeyBuilder =
                new RedisKeyBuilder("integration-test");

        RedisPolicyStore customStore =
                new RedisPolicyStore(redisTemplate, customKeyBuilder);

        RedisPolicyStore defaultStore =
                new RedisPolicyStore(
                        redisTemplate,
                        new RedisKeyBuilder("traffic-control")
                );

        String resource = "/api/namespace-test";

        TrafficPolicy policy = new TrafficPolicy(
                "namespace-policy-" + UUID.randomUUID(),
                "Namespace Isolation Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.parse("2026-01-01T10:00:00Z")
        );

        customStore.registerPolicy(resource, policy);

        String customRedisKey =
                customKeyBuilder.resourcePolicyKey(resource);

        assertTrue(Boolean.TRUE.equals(
                redisTemplate.hasKey(customRedisKey)
        ));

        assertTrue(customStore.findPolicy(resource).isPresent());

        assertTrue(defaultStore.findPolicy(resource).isEmpty());

        customStore.removePolicy(resource);

        assertFalse(Boolean.TRUE.equals(
                redisTemplate.hasKey(customRedisKey)
        ));
    }

    @Test
    void shouldPersistGlobalPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficPolicy policy = new TrafficPolicy(
                "global-" + UUID.randomUUID(),
                "Global Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                1000,
                100,
                Instant.now()
        );

        firstStore.registerPolicy(PolicyScope.global(), policy);

        TrafficPolicy storedPolicy = secondStore
                .findPolicy(PolicyScope.global())
                .orElseThrow();

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
    }

    @Test
    void shouldPersistTenantPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String tenantId = "tenant-" + UUID.randomUUID();

        TrafficPolicy policy = new TrafficPolicy(
                "tenant-policy-" + UUID.randomUUID(),
                "Tenant Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                500,
                50,
                Instant.now()
        );

        PolicyScope scope = PolicyScope.tenant(tenantId);

        firstStore.registerPolicy(scope, policy);

        TrafficPolicy storedPolicy = secondStore
                .findPolicy(scope)
                .orElseThrow();

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
    }

    @Test
    void shouldIsolateAndRemoveTenantPolicies() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope tenantOne = PolicyScope.tenant("tenant-one");
        PolicyScope tenantTwo = PolicyScope.tenant("tenant-two");

        TrafficPolicy policyOne = new TrafficPolicy(
                "policy-one",
                "Tenant One Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );

        TrafficPolicy policyTwo = new TrafficPolicy(
                "policy-two",
                "Tenant Two Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                Instant.now()
        );

        store.registerPolicy(tenantOne, policyOne);
        store.registerPolicy(tenantTwo, policyTwo);

        assertEquals(
                "policy-one",
                store.findPolicy(tenantOne).orElseThrow().getPolicyId()
        );

        assertEquals(
                "policy-two",
                store.findPolicy(tenantTwo).orElseThrow().getPolicyId()
        );

        store.removePolicy(tenantOne);

        assertTrue(store.findPolicy(tenantOne).isEmpty());
        assertTrue(store.findPolicy(tenantTwo).isPresent());
    }

    @Test
    void shouldPersistUserPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope scope = PolicyScope.user("user-" + UUID.randomUUID());

        TrafficPolicy policy = new TrafficPolicy(
                "user-policy-" + UUID.randomUUID(),
                "User Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                300,
                30,
                Instant.now()
        );

        firstStore.registerPolicy(scope, policy);

        TrafficPolicy storedPolicy = secondStore.findPolicy(scope).orElseThrow();

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
    }

    @Test
    void shouldPersistResourceScopedPolicyAcrossStoreInstances() {
        RedisPolicyStore firstStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyStore secondStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope scope = PolicyScope.resource(
                "resource-" + UUID.randomUUID()
        );

        TrafficPolicy policy = new TrafficPolicy(
                "resource-policy-" + UUID.randomUUID(),
                "Resource Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                400,
                40,
                Instant.now()
        );

        firstStore.registerPolicy(scope, policy);

        TrafficPolicy storedPolicy = secondStore.findPolicy(scope).orElseThrow();

        assertEquals(policy.getPolicyId(), storedPolicy.getPolicyId());
        assertEquals(policy.getCapacity(), storedPolicy.getCapacity());
    }

    @Test
    void shouldIsolateAndRemoveUserPolicies() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope userOne = PolicyScope.user("user-one");
        PolicyScope userTwo = PolicyScope.user("user-two");

        TrafficPolicy policyOne = createTestPolicy("user-policy-one");
        TrafficPolicy policyTwo = createTestPolicy("user-policy-two");

        store.registerPolicy(userOne, policyOne);
        store.registerPolicy(userTwo, policyTwo);

        assertEquals(
                "user-policy-one",
                store.findPolicy(userOne).orElseThrow().getPolicyId()
        );

        assertEquals(
                "user-policy-two",
                store.findPolicy(userTwo).orElseThrow().getPolicyId()
        );

        store.removePolicy(userOne);

        assertTrue(store.findPolicy(userOne).isEmpty());
        assertTrue(store.findPolicy(userTwo).isPresent());
    }

    @Test
    void shouldIsolateAndRemoveResourceScopedPolicies() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope resourceOne = PolicyScope.resource("resource-one");
        PolicyScope resourceTwo = PolicyScope.resource("resource-two");

        TrafficPolicy policyOne = createTestPolicy("resource-policy-one");
        TrafficPolicy policyTwo = createTestPolicy("resource-policy-two");

        store.registerPolicy(resourceOne, policyOne);
        store.registerPolicy(resourceTwo, policyTwo);

        assertEquals(
                "resource-policy-one",
                store.findPolicy(resourceOne).orElseThrow().getPolicyId()
        );

        assertEquals(
                "resource-policy-two",
                store.findPolicy(resourceTwo).orElseThrow().getPolicyId()
        );

        store.removePolicy(resourceOne);

        assertTrue(store.findPolicy(resourceOne).isEmpty());
        assertTrue(store.findPolicy(resourceTwo).isPresent());
    }


    @Test
    void shouldReturnAllMatchingHierarchicalPolicies() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String tenantId = "tenant-" + UUID.randomUUID();
        String userId = "user-" + UUID.randomUUID();
        String resource = "/api/orders";

        store.registerPolicy(
                PolicyScope.global(),
                createTestPolicy("global-policy"));

        store.registerPolicy(
                PolicyScope.tenant(tenantId),
                createTestPolicy("tenant-policy"));

        store.registerPolicy(
                PolicyScope.user(userId),
                createTestPolicy("user-policy"));

        store.registerPolicy(
                PolicyScope.resource(resource),
                createTestPolicy("resource-policy"));

        TrafficRequest request = new TrafficRequest(
                UUID.randomUUID().toString(),
                new TrafficSubject(userId, TrafficSubjectType.USER),
                tenantId,
                resource,
                Instant.now());

        var policies = store.findPolicies(request);

        assertEquals(4, policies.size());
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("global-policy")));
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("tenant-policy")));
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("user-policy")));
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("resource-policy")));
    }

    @Test
    void shouldReturnLegacyPoliciesAlongWithHierarchicalPolicies() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficSubject subject = new TrafficSubject(
                "user-" + UUID.randomUUID(),
                TrafficSubjectType.USER);

        String resource = "/api/payments";

        store.registerPolicy(
                subject,
                resource,
                createTestPolicy("subject-policy"));

        store.registerPolicy(
                resource,
                createTestPolicy("legacy-resource-policy"));

        store.registerPolicy(
                PolicyScope.global(),
                createTestPolicy("global-policy"));

        TrafficRequest request = new TrafficRequest(
                UUID.randomUUID().toString(),
                subject,
                resource,
                Instant.now());

        var policies = store.findPolicies(request);

        assertEquals(3, policies.size());
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("subject-policy")));
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("legacy-resource-policy")));
        assertTrue(policies.stream().anyMatch(p -> p.getPolicyId().equals("global-policy")));
    }

    @Test
    void shouldUseDefaultPolicyWhenNoOtherPolicyMatches() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        store.setDefaultPolicy(createTestPolicy("default-policy"));

        TrafficRequest request = new TrafficRequest(
                UUID.randomUUID().toString(),
                new TrafficSubject(
                        "user-" + UUID.randomUUID(),
                        TrafficSubjectType.USER),
                "/api/unconfigured",
                Instant.now());

        var policies = store.findPolicies(request);

        assertEquals(1, policies.size());
        assertEquals("default-policy", policies.getFirst().getPolicyId());
    }


    @Test
    void shouldReturnAllPoliciesInPrecedenceOrder() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String userId = "user-" + UUID.randomUUID();
        String tenantId = "tenant-" + UUID.randomUUID();
        String resource = "/api/precedence-test";

        TrafficSubject subject =
                new TrafficSubject(userId, TrafficSubjectType.USER);

        store.registerPolicy(
                subject, resource, createTestPolicy("subject-resource"));

        store.registerPolicy(
                PolicyScope.resource(resource),
                createTestPolicy("hierarchical-resource"));

        store.registerPolicy(
                resource, createTestPolicy("legacy-resource"));

        store.registerPolicy(
                PolicyScope.user(userId),
                createTestPolicy("user"));

        store.registerPolicy(
                PolicyScope.tenant(tenantId),
                createTestPolicy("tenant"));

        store.registerPolicy(
                PolicyScope.global(),
                createTestPolicy("global"));

        TrafficRequest request = new TrafficRequest(
                UUID.randomUUID().toString(),
                subject,
                tenantId,
                resource,
                Instant.now());

        var policies = store.findPolicies(request);

        assertEquals(
                java.util.List.of(
                        "subject-resource",
                        "hierarchical-resource",
                        "legacy-resource",
                        "user",
                        "tenant",
                        "global"),
                policies.stream()
                        .map(TrafficPolicy::getPolicyId)
                        .toList());
    }

    @Test
    void shouldPersistPolicyVersionAcrossStoreInstances() {
        RedisPolicyStore firstStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        RedisPolicyStore secondStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String resource = "/api/version-test";

        TrafficPolicy policy = new TrafficPolicy(
                "version-policy",
                "Version Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.now(),
                5
        );

        firstStore.registerPolicy(resource, policy);

        TrafficPolicy storedPolicy = secondStore.findPolicy(resource)
                .orElseThrow();

        assertEquals(5, storedPolicy.getVersion());
    }

    @Test
    void shouldDefaultToVersionOneForLegacyStoredPolicy() throws Exception {
        String resource = "/api/legacy-version-test";

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF("legacy-policy");
            out.writeUTF("Legacy Policy");
            out.writeUTF(TrafficPolicyType.TOKEN_BUCKET.name());
            out.writeUTF(PolicyStatus.ACTIVE.name());
            out.writeLong(100);
            out.writeLong(10);

            out.writeBoolean(false);

            Instant createdAt = Instant.parse("2026-01-01T10:00:00Z");
            out.writeLong(createdAt.getEpochSecond());
            out.writeInt(createdAt.getNano());
        }

        String legacyValue = Base64.getEncoder()
                .encodeToString(bytes.toByteArray());

        redisTemplate.opsForValue().set(
                redisKeyBuilder.resourcePolicyKey(resource),
                legacyValue
        );

        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        TrafficPolicy storedPolicy = store.findPolicy(resource).orElseThrow();

        assertEquals("legacy-policy", storedPolicy.getPolicyId());
        assertEquals(1L, storedPolicy.getVersion());
    }

    @Test
    void shouldInvalidateCacheAfterLocalPolicyUpdate() {
        RedisPolicyStore store = new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        String resource = "/api/cache/" + UUID.randomUUID();

        TrafficPolicy firstPolicy = new TrafficPolicy(
                "first-" + UUID.randomUUID(),
                "First Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "updated-" + UUID.randomUUID(),
                "Updated Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                Instant.now()
        );

        store.registerPolicy(resource, firstPolicy);

        assertEquals(
                firstPolicy.getPolicyId(),
                store.findPolicy(resource).orElseThrow().getPolicyId()
        );

        store.registerPolicy(resource, updatedPolicy);

        assertEquals(
                updatedPolicy.getPolicyId(),
                store.findPolicy(resource).orElseThrow().getPolicyId()
        );
    }

    @Test
    void shouldInvalidateCacheWhenPolicyChangeEventIsReceived() {
        RedisPolicyStore store = new RedisPolicyStore(redisTemplate, redisKeyBuilder);
        RedisPolicyCacheInvalidationListener listener =
                new RedisPolicyCacheInvalidationListener(store);

        String resource = "/api/cache/" + UUID.randomUUID();

        TrafficPolicy firstPolicy = new TrafficPolicy(
                "first-" + UUID.randomUUID(),
                "First Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );

        TrafficPolicy updatedPolicy = new TrafficPolicy(
                "updated-" + UUID.randomUUID(),
                "Updated Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                200,
                20,
                Instant.now()
        );

        store.registerPolicy(resource, firstPolicy);

        assertEquals(
                firstPolicy.getPolicyId(),
                store.findPolicy(resource).orElseThrow().getPolicyId()
        );

        // Simulate another gateway updating the policy directly in Redis.
        RedisPolicyStore anotherGatewayStore =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        anotherGatewayStore.registerPolicy(resource, updatedPolicy);

        listener.onPolicyChange(
                new PolicyChangeEvent(
                        PolicyChangeType.UPDATED,
                        null,
                        resource,
                        updatedPolicy.getPolicyId(),
                        1,
                        Instant.now()
                )
        );

        assertEquals(
                updatedPolicy.getPolicyId(),
                store.findPolicy(resource).orElseThrow().getPolicyId()
        );
    }

    @Test
    void shouldUpdateResourcePolicyWhenExpectedVersionMatches() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String resource = "/api/cas/" + UUID.randomUUID();

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "cas-policy",
                "CAS Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.now(),
                1
        );

        TrafficPolicy updatedPolicy = originalPolicy.withVersion(2);

        store.registerPolicy(resource, originalPolicy);

        boolean updated = store.updatePolicyIfVersionMatches(
                resource,
                originalPolicy,
                updatedPolicy
        );

        assertTrue(updated);

        TrafficPolicy storedPolicy = store.findPolicy(resource).orElseThrow();

        assertEquals(2L, storedPolicy.getVersion());
        assertEquals(originalPolicy.getPolicyId(), storedPolicy.getPolicyId());
    }
    @Test
    void shouldRejectResourcePolicyUpdateWhenExpectedPolicyIsStale() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        String resource = "/api/cas/" + UUID.randomUUID();

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "cas-policy",
                "CAS Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.now(),
                1
        );

        TrafficPolicy latestPolicy = originalPolicy.withVersion(2);
        TrafficPolicy staleUpdate = originalPolicy.withVersion(2);

        store.registerPolicy(resource, originalPolicy);

        assertTrue(store.updatePolicyIfVersionMatches(
                resource,
                originalPolicy,
                latestPolicy
        ));

        boolean updated = store.updatePolicyIfVersionMatches(
                resource,
                originalPolicy,
                staleUpdate
        );

        assertFalse(updated);

        TrafficPolicy storedPolicy = store.findPolicy(resource).orElseThrow();

        assertEquals(2L, storedPolicy.getVersion());
    }

    @Test
    void shouldUpdateScopedPolicyWhenExpectedVersionMatches() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope scope = PolicyScope.tenant(UUID.randomUUID().toString());

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "scoped-cas-policy",
                "Scoped CAS Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.now(),
                1
        );

        TrafficPolicy updatedPolicy = originalPolicy.withVersion(2);

        store.registerPolicy(scope, originalPolicy);

        boolean updated = store.updatePolicyIfVersionMatches(
                scope,
                originalPolicy,
                updatedPolicy
        );

        assertTrue(updated);

        TrafficPolicy storedPolicy = store.findPolicy(scope).orElseThrow();

        assertEquals(2L, storedPolicy.getVersion());
        assertEquals(originalPolicy.getPolicyId(), storedPolicy.getPolicyId());
    }

    @Test
    void shouldRejectScopedPolicyUpdateWhenExpectedPolicyIsStale() {
        RedisPolicyStore store =
                new RedisPolicyStore(redisTemplate, redisKeyBuilder);

        PolicyScope scope = PolicyScope.tenant(UUID.randomUUID().toString());

        TrafficPolicy originalPolicy = new TrafficPolicy(
                "scoped-cas-policy",
                "Scoped CAS Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                null,
                Instant.now(),
                1
        );

        TrafficPolicy latestPolicy = originalPolicy.withVersion(2);

        store.registerPolicy(scope, originalPolicy);

        assertTrue(store.updatePolicyIfVersionMatches(
                scope,
                originalPolicy,
                latestPolicy
        ));

        boolean updated = store.updatePolicyIfVersionMatches(
                scope,
                originalPolicy,
                originalPolicy.withVersion(3)
        );

        assertFalse(updated);

        TrafficPolicy storedPolicy = store.findPolicy(scope).orElseThrow();

        assertEquals(2L, storedPolicy.getVersion());
    }

    private TrafficPolicy createTestPolicy(String policyId) {
        return new TrafficPolicy(
                policyId,
                "Test Policy",
                TrafficPolicyType.TOKEN_BUCKET,
                PolicyStatus.ACTIVE,
                100,
                10,
                Instant.now()
        );
    }
}
