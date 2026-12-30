package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficRequest;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubject;
import com.yashdotdev.distributed_traffic_control.traffic.TrafficSubjectType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class RedisPolicyStore implements PolicyStore, PolicyProvider {

    private static final long CACHE_TTL_NANOS = Duration.ofSeconds(30).toNanos();

    private static final int MAX_CACHE_SIZE = 10_000;

    private final Map<String, CacheEntry> policyCache = new ConcurrentHashMap<>();

    private final StringRedisTemplate redisTemplate;

    private final RedisKeyBuilder redisKeyBuilder;

    public RedisPolicyStore(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder redisKeyBuilder) {

        this.redisTemplate = Objects.requireNonNull(
                redisTemplate,
                "redisTemplate must not be null"
        );

        this.redisKeyBuilder = Objects.requireNonNull(
                redisKeyBuilder,
                "redisKeyBuilder must not be null"
        );
    }

    @Override
    public void registerPolicy(String resource, TrafficPolicy policy) {
        validateResource(resource);
        Objects.requireNonNull(policy, "policy must not be null");

        redisTemplate.opsForValue().set(
                resourceKey(resource),
                serialize(policy)
        );

        redisTemplate.opsForSet().add(
                redisKeyBuilder.resourceIndexKey(),
                resource
        );

        clearCache();
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(String resource) {
        validateResource(resource);
        return readPolicy(resourceKey(resource));
    }

    @Override
    public List<PolicyRegistration> findAllPolicies() {
        Set<String> resources = redisTemplate.opsForSet()
                .members(redisKeyBuilder.resourceIndexKey());

        if (resources == null || resources.isEmpty()) {
            return List.of();
        }

        return resources.stream()
                .map(resource -> findPolicy(resource)
                        .map(policy -> new PolicyRegistration(resource, policy)))
                .flatMap(Optional::stream)
                .toList();
    }

    @Override
    public void removePolicy(String resource) {
        validateResource(resource);

        redisTemplate.delete(resourceKey(resource));

        redisTemplate.opsForSet().remove(
                redisKeyBuilder.resourceIndexKey(),
                resource
        );

        clearCache();
    }

    @Override
    public void setDefaultPolicy(TrafficPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");

        redisTemplate.opsForValue().set(
                redisKeyBuilder.defaultPolicyKey(),
                serialize(policy)
        );

        clearCache();
    }

    /**
     * Initializes the default policy only if Redis does not already contain one.
     * Existing configuration is therefore preserved across application restarts.
     */
    @Override
    public void initializeDefaultPolicy(TrafficPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");

        redisTemplate.opsForValue().setIfAbsent(
                redisKeyBuilder.defaultPolicyKey(),
                serialize(policy)
        );

        clearCache();
    }

    @Override
    public Optional<TrafficPolicy> findDefaultPolicy() {
        return readPolicy(redisKeyBuilder.defaultPolicyKey());
    }

    public void registerPolicy(
            TrafficSubject subject,
            String resource,
            TrafficPolicy policy) {

        Objects.requireNonNull(subject, "subject must not be null");
        validateResource(resource);
        Objects.requireNonNull(policy, "policy must not be null");

        redisTemplate.opsForValue().set(
                subjectKey(subject, resource),
                serialize(policy)
        );

        clearCache();
    }

    public Optional<TrafficPolicy> findPolicy(
            TrafficSubject subject,
            String resource) {

        Objects.requireNonNull(subject, "subject must not be null");
        validateResource(resource);

        return readPolicy(subjectKey(subject, resource));
    }

    public void removePolicy(TrafficSubject subject, String resource) {
        Objects.requireNonNull(subject, "subject must not be null");
        validateResource(resource);

        redisTemplate.delete(subjectKey(subject, resource));

        clearCache();
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        Optional<TrafficPolicy> subjectPolicy =
                findPolicy(request.getSubject(), request.getResource());

        if (subjectPolicy.isPresent()) {
            return subjectPolicy;
        }

        Optional<TrafficPolicy> resourcePolicy =
                findPolicy(request.getResource());

        if (resourcePolicy.isPresent()) {
            return resourcePolicy;
        }

        return findDefaultPolicy();
    }

    @Override
    public void registerPolicy(PolicyScope scope, TrafficPolicy policy) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        String key = hierarchicalPolicyKey(scope);

        redisTemplate.opsForValue().set(key, serialize(policy));

        clearCache();
    }

    @Override
    public boolean updatePolicyIfVersionMatches(
            String resource,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy) {

        validateResource(resource);
        Objects.requireNonNull(expectedPolicy, "expectedPolicy must not be null");
        Objects.requireNonNull(updatedPolicy, "updatedPolicy must not be null");

        Long result = redisTemplate.execute(
                UPDATE_POLICY_SCRIPT,
                List.of(resourceKey(resource)),
                serialize(expectedPolicy),
                serialize(updatedPolicy)
        );

        boolean updated = Long.valueOf(1L).equals(result);

        clearCache();

        return updated;
    }

    @Override
    public boolean updatePolicyIfVersionMatches(
            PolicyScope scope,
            TrafficPolicy expectedPolicy,
            TrafficPolicy updatedPolicy) {

        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(expectedPolicy, "expectedPolicy must not be null");
        Objects.requireNonNull(updatedPolicy, "updatedPolicy must not be null");

        Long result = redisTemplate.execute(
                UPDATE_POLICY_SCRIPT,
                List.of(hierarchicalPolicyKey(scope)),
                serialize(expectedPolicy),
                serialize(updatedPolicy)
        );

        boolean updated = Long.valueOf(1L).equals(result);

        if (updated) {
            clearCache();
        }

        return updated;
    }

    @Override
    public Optional<TrafficPolicy> findPolicy(PolicyScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");

        return readPolicy(hierarchicalPolicyKey(scope));
    }

    @Override
    public void removePolicy(PolicyScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");

        redisTemplate.delete(hierarchicalPolicyKey(scope));

        clearCache();
    }


    @Override
    public List<TrafficPolicy> findPolicies(TrafficRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        List<TrafficPolicy> matchingPolicies = new ArrayList<>();

        // 1. Legacy subject-resource policy
        findPolicy(request.getSubject(), request.getResource())
                .ifPresent(matchingPolicies::add);

        // 2. Hierarchical resource policy
        findPolicy(PolicyScope.resource(request.getResource()))
                .ifPresent(matchingPolicies::add);

        // 3. Legacy resource policy
        findPolicy(request.getResource())
                .ifPresent(matchingPolicies::add);

        // 4. User policy
        if (request.getSubject().getType() == TrafficSubjectType.USER) {
            findPolicy(PolicyScope.user(request.getSubject().getSubjectId()))
                    .ifPresent(matchingPolicies::add);
        }

        // 5. Tenant policy
        if (request.getTenantId() != null) {
            findPolicy(PolicyScope.tenant(request.getTenantId()))
                    .ifPresent(matchingPolicies::add);
        }

        // 6. Global policy
        findPolicy(PolicyScope.global())
                .ifPresent(matchingPolicies::add);

        if (matchingPolicies.isEmpty()) {
            findDefaultPolicy().ifPresent(matchingPolicies::add);
        }

        return List.copyOf(matchingPolicies);
    }


    private String hierarchicalPolicyKey(PolicyScope scope) {
        return switch (scope.level()) {
            case GLOBAL -> redisKeyBuilder.globalPolicyKey();
            case TENANT -> redisKeyBuilder.tenantPolicyKey(scope.identifier());
            case USER -> redisKeyBuilder.userPolicyKey(scope.identifier());
            case RESOURCE ->
                    redisKeyBuilder.scopedResourcePolicyKey(scope.identifier());
        };
    }

    private Optional<TrafficPolicy> readPolicy(String key) {
        long now = System.nanoTime();

        CacheEntry cached = policyCache.get(key);

        if (cached != null) {
            if (now < cached.expiresAtNanos()) {
                return cached.policy();
            }

            policyCache.remove(key, cached);
        }

        String value = redisTemplate.opsForValue().get(key);

        Optional<TrafficPolicy> policy = value == null
                ? Optional.empty()
                : Optional.of(deserialize(value));

        if (policyCache.size() >= MAX_CACHE_SIZE) {
            policyCache.clear();
        }

        policyCache.put(
                key,
                new CacheEntry(policy, now + CACHE_TTL_NANOS)
        );

        return policy;
    }

    /**
     * Clears cached policies after local or remote policy changes.
     */
    public void clearCache() {
        policyCache.clear();
    }

    private record CacheEntry(
            Optional<TrafficPolicy> policy,
            long expiresAtNanos
    ) {
    }

    private String resourceKey(String resource) {
        return redisKeyBuilder.resourcePolicyKey(resource);
    }

    private String subjectKey(TrafficSubject subject, String resource) {
        return redisKeyBuilder.subjectPolicyKey(subject, resource);
    }

    private String serialize(TrafficPolicy policy) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();

            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeUTF(policy.getPolicyId());
                out.writeUTF(policy.getName());
                out.writeUTF(policy.getType().name());
                out.writeUTF(policy.getStatus().name());
                out.writeLong(policy.getCapacity());
                out.writeLong(policy.getRefillRate());

                Duration window = policy.getWindowDuration();
                out.writeBoolean(window != null);

                if (window != null) {
                    out.writeLong(window.getSeconds());
                    out.writeInt(window.getNano());
                }

                Instant createdAt = policy.getCreatedAt();
                out.writeLong(createdAt.getEpochSecond());
                out.writeInt(createdAt.getNano());

                out.writeLong(policy.getVersion());
            }

            return java.util.Base64.getEncoder()
                    .encodeToString(bytes.toByteArray());

        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Could not serialize traffic policy",
                    exception
            );
        }
    }

    private TrafficPolicy deserialize(String value) {
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(value);

            try (DataInputStream in =
                         new DataInputStream(new ByteArrayInputStream(bytes))) {

                String policyId = in.readUTF();
                String name = in.readUTF();

                TrafficPolicyType type =
                        TrafficPolicyType.valueOf(in.readUTF());

                PolicyStatus status =
                        PolicyStatus.valueOf(in.readUTF());

                long capacity = in.readLong();
                long refillRate = in.readLong();

                Duration window = null;

                if (in.readBoolean()) {
                    window = Duration.ofSeconds(
                            in.readLong(),
                            in.readInt()
                    );
                }

                Instant createdAt = Instant.ofEpochSecond(
                        in.readLong(),
                        in.readInt()
                );

                long version = in.available() > 0
                        ? in.readLong()
                        : 1L;

                if (in.available() != 0) {
                    throw new IllegalStateException(
                            "Unexpected trailing data in stored traffic policy"
                    );
                }

                return new TrafficPolicy(
                        policyId,
                        name,
                        type,
                        status,
                        capacity,
                        refillRate,
                        window,
                        createdAt,
                        version
                );
            }

        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Could not deserialize stored traffic policy",
                    exception
            );
        }
    }

    private static final DefaultRedisScript<Long> UPDATE_POLICY_SCRIPT =
            new DefaultRedisScript<>(
                    """
                    local current = redis.call('GET', KEYS[1])
                    if current == ARGV[1] then
                        redis.call('SET', KEYS[1], ARGV[2])
                        return 1
                    end
                    return 0
                    """,
                    Long.class
            );

    private void validateResource(String resource) {
        if (resource == null || resource.isBlank()) {
            throw new IllegalArgumentException(
                    "resource must not be null or blank"
            );
        }
    }
}
