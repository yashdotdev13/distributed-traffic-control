package com.yashdotdev.distributed_traffic_control.lease;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.quota.QuotaKey;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class RedisLeaseCoordinator
        implements LeaseCoordinator, TokenBucketCoordinator {

    private static final String DEFAULT_NAMESPACE = "traffic-control";

    private static final long MAX_SAFE_LUA_INTEGER = 9_007_199_254_740_991L;

    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT =
            new DefaultRedisScript<>("""
            local capacity = tonumber(ARGV[1])
            local refillRate = tonumber(ARGV[2])

            -- Use Redis server time so all gateways share one clock.
            local redisTime = redis.call('TIME')
            local now = tonumber(redisTime[1]) * 1000
                + math.floor(tonumber(redisTime[2]) / 1000)

            if not capacity or capacity <= 0
               or not refillRate or refillRate <= 0 then
                return -1
            end

            -- Read the current shared bucket state.
            local state = redis.call(
                'HMGET',
                KEYS[1],
                'tokens',
                'lastRefillMillis',
                'refillRate'
            )

            local tokens = tonumber(state[1])
            local lastRefill = tonumber(state[2])
            local previousRefillRate = tonumber(state[3])

            -- Initialize only when the bucket does not exist.
            if redis.call('EXISTS', KEYS[1]) == 0 then
                tokens = capacity
                lastRefill = now
                previousRefillRate = refillRate
            else
                -- Existing buckets must contain valid token and timestamp fields.
                if not tokens or not lastRefill then
                    return -1
                end

                -- Migrate a legacy bucket without resetting its token balance.
                if not previousRefillRate then
                    previousRefillRate = refillRate
                elseif previousRefillRate <= 0 then
                    return -1
                end
            end

            -- Reject invalid or out-of-range stored state.
            if tokens < 0 or lastRefill < 0 then
                return -1
            end

            -- Refill using the previously applied refill rate.
            if now > lastRefill then
                local elapsed = now - lastRefill
                local tokensNeeded = capacity - tokens
                local elapsedSeconds = elapsed / 1000

                -- Saturate before multiplication to avoid unnecessarily
                -- large intermediate values.
                if elapsedSeconds >= tokensNeeded / previousRefillRate then
                    tokens = capacity
                else
                    tokens = tokens + elapsedSeconds * previousRefillRate
                end

                lastRefill = now

                -- Apply the new rate only after processing elapsed time.
                previousRefillRate = refillRate
            end

            -- Immediately enforce a reduced capacity.
            tokens = math.min(tokens, capacity)

            -- Reject without consuming when fewer than one token remains.
            if tokens < 1 then
                redis.call(
                    'HSET',
                    KEYS[1],
                    'tokens', tostring(tokens),
                    'lastRefillMillis', tostring(lastRefill),
                    'refillRate', tostring(previousRefillRate)
                )

                return -1
            end

            -- Atomically consume one token.
            tokens = tokens - 1

            redis.call(
                'HSET',
                KEYS[1],
                'tokens', tostring(tokens),
                'lastRefillMillis', tostring(lastRefill),
                'refillRate', tostring(previousRefillRate)
            )

            return math.floor(tokens)
            """, Long.class);

    private static final DefaultRedisScript<Long> INITIALIZE_TOKEN_BUCKET_SCRIPT =
            new DefaultRedisScript<>("""
                    if redis.call('EXISTS', KEYS[1]) == 1 then
                        return 0
                    end

                    local redisTime = redis.call('TIME')
                    local now = tonumber(redisTime[1]) * 1000
                        + math.floor(tonumber(redisTime[2]) / 1000)

                    redis.call(
                        'HSET',
                        KEYS[1],
                        'tokens', ARGV[1],
                        'lastRefillMillis', tostring(now)
                    )

                    return 1
                    """, Long.class);

    /**
     * Atomically acquires a lease from the global capacity pool.
     * <p>
     * The script first reclaims expired leases and returns their unused
     * capacity to the global pool. It then checks available capacity,
     * allocates the requested capacity, creates the lease hash, and
     * registers the lease with its expiry timestamp.
     * <p>
     * KEYS[1] = global capacity key
     * KEYS[2] = new lease hash key
     * KEYS[3] = lease expiry registry key (sorted set)
     * <p>
     * ARGV[1] = requested capacity
     * ARGV[2] = node id
     * ARGV[3] = lease duration in milliseconds
     * <p>
     * Redis TIME is used to calculate issuedAt and expiresAt timestamps.
     * <p>
     * Returns:
     * {0} = acquisition rejected (invalid request or insufficient/unregistered capacity)
     * {1, issuedAtMillis, expiresAtMillis} = lease acquired
     */

    private static final DefaultRedisScript<List> ACQUIRE_LEASE_SCRIPT =
            new DefaultRedisScript<>("""
                    local requested = tonumber(ARGV[1])
                    local leaseDurationMillis = tonumber(ARGV[3])

                    if not requested or requested <= 0
                       or not leaseDurationMillis or leaseDurationMillis <= 0 then
                        return {0}
                    end

                    local redisTime = redis.call('TIME')
                    local issuedAtMillis = tonumber(redisTime[1]) * 1000
                        + math.floor(tonumber(redisTime[2]) / 1000)

                    local expiresAtMillis = issuedAtMillis + leaseDurationMillis

                    local available = redis.call('GET', KEYS[1])

                    if not available then
                        return {0}
                    end

                    available = tonumber(available)

                    local expiredLeaseKeys = redis.call(
                        'ZRANGEBYSCORE',
                        KEYS[3],
                        '-inf',
                        issuedAtMillis
                    )

                    for _, expiredLeaseKey in ipairs(expiredLeaseKeys) do
                        if redis.call('EXISTS', expiredLeaseKey) == 1 then
                            local remainingValue = redis.call(
                                'HGET',
                                expiredLeaseKey,
                                'remainingCapacity'
                            )

                            if remainingValue then
                                local remaining = tonumber(remainingValue)

                                if remaining and remaining > 0 then
                                    redis.call('INCRBY', KEYS[1], remaining)
                                    available = available + remaining
                                end
                            end

                            redis.call('DEL', expiredLeaseKey)
                        end

                        redis.call('ZREM', KEYS[3], expiredLeaseKey)
                    end

                    if available < requested then
                        return {0}
                    end

                    redis.call('DECRBY', KEYS[1], requested)

                    redis.call(
                        'HSET',
                        KEYS[2],
                        'nodeId', ARGV[2],
                        'allocatedCapacity', ARGV[1],
                        'remainingCapacity', ARGV[1],
                        'issuedAt', tostring(issuedAtMillis),
                        'expiresAt', tostring(expiresAtMillis)
                    )

                    redis.call(
                        'ZADD',
                        KEYS[3],
                        expiresAtMillis,
                        KEYS[2]
                    )

                    return {1, issuedAtMillis, expiresAtMillis}
                    """, List.class);


    private static final DefaultRedisScript<Long> RECOVER_EXPIRED_LEASES_SCRIPT =
            new DefaultRedisScript<>("""
                local redisTime = redis.call('TIME')
                local nowMillis = tonumber(redisTime[1]) * 1000
                    + math.floor(tonumber(redisTime[2]) / 1000)

                local expiredLeaseKeys = redis.call(
                    'ZRANGEBYSCORE',
                    KEYS[2],
                    '-inf',
                    nowMillis
                )

                local recoveredCount = 0

                for _, leaseKey in ipairs(expiredLeaseKeys) do
                    if redis.call('EXISTS', leaseKey) == 1 then
                        local remainingValue = redis.call(
                            'HGET',
                            leaseKey,
                            'remainingCapacity'
                        )

                        if remainingValue then
                            local remaining = tonumber(remainingValue)

                            if remaining and remaining > 0
                               and redis.call('EXISTS', KEYS[1]) == 1 then
                                redis.call('INCRBY', KEYS[1], remaining)
                            end
                        end

                        redis.call('DEL', leaseKey)
                        recoveredCount = recoveredCount + 1
                    end

                    redis.call('ZREM', KEYS[2], leaseKey)
                end

                return recoveredCount
                """, Long.class);



    /**
     * Atomically consumes the requested capacity from a lease.
     * <p>
     * KEYS[1] = lease hash key
     * <p>
     * ARGV[1] = requested capacity
     * ARGV[2] = node id
     * <p>
     * Redis TIME is used to validate lease expiry.
     * The script verifies lease existence, ownership, expiry, and
     * available remaining capacity before consuming.
     * <p>
     * Returns:
     * >= 0 -> remaining capacity after consumption
     * -1   -> lease missing
     * -2   -> wrong owner
     * -3   -> lease expired
     * -4   -> invalid request or insufficient remaining capacity
     */
    private static final DefaultRedisScript<Long> CONSUME_LEASE_SCRIPT =
            new DefaultRedisScript<>("""
                local requested = tonumber(ARGV[1])
                local nodeId = ARGV[2]

                if not requested or requested <= 0 then
                    return -4
                end

                local redisTime = redis.call('TIME')
                local nowMillis = tonumber(redisTime[1]) * 1000
                    + math.floor(tonumber(redisTime[2]) / 1000)

                if redis.call('EXISTS', KEYS[1]) == 0 then
                    return -1
                end

                local owner = redis.call('HGET', KEYS[1], 'nodeId')
                if owner ~= nodeId then
                    return -2
                end

                local expiresAt = tonumber(
                    redis.call('HGET', KEYS[1], 'expiresAt')
                )

                if not expiresAt or expiresAt <= nowMillis then
                    return -3
                end

                local remaining = tonumber(
                    redis.call('HGET', KEYS[1], 'remainingCapacity')
                )

                if not remaining or remaining < requested then
                    return -4
                end

                remaining = redis.call(
                    'HINCRBY',
                    KEYS[1],
                    'remainingCapacity',
                    -requested
                )

                return remaining
                """, Long.class);


    /**
     * Atomically renews a lease owned by the requesting node.
     * <p>
     * KEYS[1] = lease hash key
     * KEYS[2] = lease expiry registry key (sorted set)
     * <p>
     * ARGV[1] = node id
     * ARGV[2] = extension duration in milliseconds
     * <p>
     * Redis TIME is used to validate that the lease has not expired.
     * The extension is added to the existing expiry timestamp, and
     * both the lease hash and expiry registry are updated atomically.
     * <p>
     * Returns:
     * "0" = renewal rejected
     * "1|newExpiresAtMillis" = renewal successful
     */
    private static final DefaultRedisScript<String> RENEW_LEASE_SCRIPT =
            new DefaultRedisScript<>("""
                local nodeId = ARGV[1]
                local extensionMillis = tonumber(ARGV[2])

                if not extensionMillis or extensionMillis <= 0 then
                    return '0'
                end

                local redisTime = redis.call('TIME')
                local nowMillis = tonumber(redisTime[1]) * 1000
                    + math.floor(tonumber(redisTime[2]) / 1000)

                if redis.call('EXISTS', KEYS[1]) == 0 then
                    return '0'
                end

                local owner = redis.call('HGET', KEYS[1], 'nodeId')
                if owner ~= nodeId then
                    return '0'
                end

                local expiresAt = tonumber(
                    redis.call('HGET', KEYS[1], 'expiresAt')
                )

                if not expiresAt or expiresAt <= nowMillis then
                    return '0'
                end

                local newExpiresAt = expiresAt + extensionMillis

                redis.call(
                    'HSET',
                    KEYS[1],
                    'expiresAt',
                    tostring(newExpiresAt)
                )

                redis.call(
                    'ZADD',
                    KEYS[2],
                    newExpiresAt,
                    KEYS[1]
                )

                return '1|' .. tostring(newExpiresAt)
                """, String.class);


    /**
     * Atomically:
     * <p>
     * 1. Verifies lease exists.
     * 2. Reads remaining capacity.
     * 3. Deletes lease.
     * 4. Removes it from expiry registry.
     * 5. Returns unused capacity to global capacity.
     * <p>
     * KEYS[1] = lease key
     * KEYS[2] = global capacity key
     * KEYS[3] = lease registry key
     */

    private static final DefaultRedisScript<Long> RELEASE_LEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then
                return 0
            end

            local leaseNodeId = redis.call(
                'HGET',
                KEYS[1],
                'nodeId'
            )

            if leaseNodeId ~= ARGV[1] then
                return -1
            end

            local remainingValue = redis.call(
                'HGET',
                KEYS[1],
                'remainingCapacity'
            )

            local remaining = 0

            if remainingValue then
                remaining = tonumber(remainingValue)

                if not remaining then
                    remaining = 0
                end
            end

            redis.call('DEL', KEYS[1])

            redis.call(
                'ZREM',
                KEYS[3],
                KEYS[1]
            )

            if remaining > 0
               and redis.call('EXISTS', KEYS[2]) == 1 then

                redis.call(
                    'INCRBY',
                    KEYS[2],
                    remaining
                )
            end

            return 1
            """, Long.class);


    private final StringRedisTemplate redisTemplate;
    private final RedisKeyBuilder keyBuilder;
    private final ObservationRegistry observationRegistry;

    public RedisLeaseCoordinator(StringRedisTemplate redisTemplate) {
        this(redisTemplate, new RedisKeyBuilder(DEFAULT_NAMESPACE), Clock.systemUTC(), null);
    }

    public RedisLeaseCoordinator(StringRedisTemplate redisTemplate, Clock clock) {
        this(redisTemplate, new RedisKeyBuilder(DEFAULT_NAMESPACE), clock, null);
    }

    public RedisLeaseCoordinator(
            StringRedisTemplate redisTemplate,
            Clock clock,
            ObservationRegistry observationRegistry) {
        this(redisTemplate, new RedisKeyBuilder(DEFAULT_NAMESPACE), clock, observationRegistry);
    }

    public RedisLeaseCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder keyBuilder) {
        this(redisTemplate, keyBuilder, Clock.systemUTC(), null);
    }

    public RedisLeaseCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder keyBuilder,
            Clock clock) {
        this(redisTemplate, keyBuilder, clock, null);
    }

    public RedisLeaseCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder keyBuilder,
            Clock clock,
            ObservationRegistry observationRegistry) {
        if (redisTemplate == null) {
            throw new IllegalArgumentException("redisTemplate must not be null");
        }
        if (keyBuilder == null) {
            throw new IllegalArgumentException("keyBuilder must not be null");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock must not be null");
        }

        this.redisTemplate = redisTemplate;
        this.keyBuilder = keyBuilder;
        this.observationRegistry = observationRegistry;
    }

    public RedisKeyBuilder getKeyBuilder() {
        return keyBuilder;
    }

    @Override
    public void registerCapacity(GlobalCapacityKey capacityKey, long capacity) {
        if (capacityKey == null) {
            throw new IllegalArgumentException("capacityKey must not be null");
        }

        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "capacity must be greater than zero");
        }

        redisTemplate.opsForValue().setIfAbsent(
                keyBuilder.globalCapacityKey(capacityKey),
                String.valueOf(capacity));

        redisTemplate.execute(
                INITIALIZE_TOKEN_BUCKET_SCRIPT,
                List.of(buildTokenBucketRedisKey(capacityKey)),
                String.valueOf(capacity));
    }

    @Override
    public boolean removeCapacity(GlobalCapacityKey capacityKey) {
        if (capacityKey == null) {
            throw new IllegalArgumentException(
                    "capacityKey must not be null");
        }

        Boolean capacityDeleted = redisTemplate.delete(
                keyBuilder.globalCapacityKey(capacityKey));

        Boolean tokenBucketDeleted = redisTemplate.delete(
                buildTokenBucketRedisKey(capacityKey));

        return Boolean.TRUE.equals(capacityDeleted)
                || Boolean.TRUE.equals(tokenBucketDeleted);
    }


    @Override
    public Optional<QuotaLease> acquireLease(
            QuotaKey quotaKey,
            String nodeId,
            long requestedCapacity,
            Duration leaseDuration) {

        validateQuotaKey(quotaKey);

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId must not be null or blank");
        }
        if (requestedCapacity <= 0) {
            throw new IllegalArgumentException("requestedCapacity must be greater than zero");
        }
        if (leaseDuration == null || leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be greater than zero");
        }

        String leaseId = UUID.randomUUID().toString();

        GlobalCapacityKey capacityKey = new GlobalCapacityKey(
                quotaKey.getPolicyId(),
                quotaKey.getResources());

        String quotaRedisKey = keyBuilder.globalCapacityKey(capacityKey);
        String leaseRedisKey = keyBuilder.leaseKey(leaseId);
        String leaseRegistryRedisKey = keyBuilder.leaseRegistryKey(capacityKey);

        List<?> result = observe(
                "redis.lease.acquire",
                () -> redisTemplate.execute(
                        ACQUIRE_LEASE_SCRIPT,
                        List.of(quotaRedisKey, leaseRedisKey, leaseRegistryRedisKey),
                        String.valueOf(requestedCapacity),
                        nodeId,
                        String.valueOf(leaseDuration.toMillis())));

        if (result == null || result.isEmpty()
                || !(result.get(0) instanceof Number status)
                || status.longValue() != 1L) {
            return Optional.empty();
        }

        if (result.size() != 3
                || !(result.get(1) instanceof Number issuedAtMillis)
                || !(result.get(2) instanceof Number expiresAtMillis)) {
            throw new IllegalStateException("Redis returned an invalid lease acquisition response");
        }

        Instant issuedAt = Instant.ofEpochMilli(issuedAtMillis.longValue());
        Instant expiresAt = Instant.ofEpochMilli(expiresAtMillis.longValue());

        QuotaLease lease = new QuotaLease(
                leaseId,
                quotaKey,
                nodeId,
                requestedCapacity,
                issuedAt,
                expiresAt);

        return Optional.of(lease);
    }


    @Override
    public LeaseConsumptionResult tryConsume(
            QuotaLease lease,
            String nodeId,
            Instant currentTime) {

        if (lease == null) {
            throw new IllegalArgumentException("lease must not be null");
        }
        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId must not be null or blank");
        }
        if (currentTime == null) {
            throw new IllegalArgumentException("currentTime must not be null");
        }

        String leaseRedisKey = keyBuilder.leaseKey(lease.getLeaseId());

        Long result = observe(
                "redis.lease.consume",
                () -> redisTemplate.execute(
                        CONSUME_LEASE_SCRIPT,
                        List.of(leaseRedisKey),
                        "1",
                        nodeId));

        if (result == null) {
            return new LeaseConsumptionResult(false, 0);
        }

        if (result < 0) {
            long remainingCapacity =
                    (result == -1L || result == -4L)
                            ? 0
                            : lease.getRemainingCapacity();

            return new LeaseConsumptionResult(false, remainingCapacity);
        }

        lease.consume();

        return new LeaseConsumptionResult(true, result);
    }

    @Override
    public boolean renewLease(
            QuotaLease lease,
            String nodeId,
            Duration extension) {

        if (lease == null) {
            throw new IllegalArgumentException("lease must not be null");
        }
        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId must not be null or blank");
        }
        if (extension == null || extension.isZero() || extension.isNegative()) {
            throw new IllegalArgumentException("extension must be greater than zero");
        }

        long extensionMillis = extension.toMillis();
        if (extensionMillis <= 0) {
            throw new IllegalArgumentException("extension must be at least one millisecond");
        }

        String leaseRedisKey = keyBuilder.leaseKey(lease.getLeaseId());
        String registryRedisKey = keyBuilder.leaseRegistryKey(
                new GlobalCapacityKey(
                        lease.getQuotaKey().getPolicyId(),
                        lease.getQuotaKey().getResources()));

        String result = observe(
                "redis.lease.renew",
                () -> redisTemplate.execute(
                        RENEW_LEASE_SCRIPT,
                        List.of(leaseRedisKey, registryRedisKey),
                        nodeId,
                        String.valueOf(extensionMillis)));

        if (result == null || !result.startsWith("1|")) {
            return false;
        }

        String[] parts = result.split("\\|", -1);
        if (parts.length != 2) {
            throw new IllegalStateException("Redis returned an invalid lease renewal response");
        }

        long newExpiresAtMillis;
        try {
            newExpiresAtMillis = Long.parseLong(parts[1]);
        }
        catch (NumberFormatException exception) {
            throw new IllegalStateException(
                    "Redis returned an invalid lease expiry timestamp",
                    exception);
        }

        lease.updateExpiry(Instant.ofEpochMilli(newExpiresAtMillis));

        return true;
    }


    @Override
    public boolean releaseLease(QuotaLease lease) {
        if (lease == null) {
            throw new IllegalArgumentException("lease must not be null");
        }

        String leaseRedisKey = keyBuilder.leaseKey(lease.getLeaseId());
        QuotaKey quotaKey = lease.getQuotaKey();
        GlobalCapacityKey capacityKey = new GlobalCapacityKey(quotaKey.getPolicyId(), quotaKey.getResources());
        String quotaRedisKey = keyBuilder.globalCapacityKey(capacityKey);
        String leaseRegistryRedisKey = keyBuilder.leaseRegistryKey(capacityKey);
        Long result = observe(
                "redis.lease.release",
                () -> redisTemplate.execute(
                        RELEASE_LEASE_SCRIPT,
                        List.of(leaseRedisKey, quotaRedisKey, leaseRegistryRedisKey),
                        lease.getNodeId()));

        return Long.valueOf(1L).equals(result);
    }

    @Override
    public long tryConsume(GlobalCapacityKey capacityKey, long capacity, long refillRate, Instant currentTime) {

        if (capacityKey == null) {
            throw new IllegalArgumentException("capacityKey must not be null");
        }
        if (capacity <= 0 || refillRate <= 0) {
            throw new IllegalArgumentException(
                    "capacity and refillRate must be greater than zero");
        }

        if (capacity > MAX_SAFE_LUA_INTEGER
                || refillRate > MAX_SAFE_LUA_INTEGER) {
            throw new IllegalArgumentException(
                    "capacity and refillRate must not exceed "
                            + MAX_SAFE_LUA_INTEGER);
        }
        if (currentTime == null) {
            throw new IllegalArgumentException("currentTime must not be null");
        }
        String key = buildTokenBucketRedisKey(capacityKey);
        Long result = observe("redis.token-bucket.consume",
                () -> redisTemplate.execute(TOKEN_BUCKET_SCRIPT, List.of(key),
                        String.valueOf(capacity), String.valueOf(refillRate)));

        return result == null ? -1L : result;
    }


    @Override
    public int recoverExpiredLeases(GlobalCapacityKey capacityKey) {
        if (capacityKey == null) {
            throw new IllegalArgumentException("capacityKey must not be null");
        }

        String quotaRedisKey = keyBuilder.globalCapacityKey(capacityKey);
        String leaseRegistryRedisKey = keyBuilder.leaseRegistryKey(capacityKey);

        Long recoveredCount = observe(
                "redis.lease.recover",
                () -> redisTemplate.execute(
                        RECOVER_EXPIRED_LEASES_SCRIPT,
                        List.of(quotaRedisKey, leaseRegistryRedisKey)));

        return recoveredCount == null ? 0 : Math.toIntExact(recoveredCount);
    }


    private String buildTokenBucketRedisKey(GlobalCapacityKey capacityKey) {
        return keyBuilder.tokenBucketKey(capacityKey);
    }

    private void validateQuotaKey(QuotaKey quotaKey) {
        if (quotaKey == null) {
            throw new IllegalArgumentException("quotaKey must not be null");
        }
    }

    private <T> T observe(
            String name,
            java.util.function.Supplier<T> operation) {

        if (observationRegistry == null) {
            return operation.get();
        }
        return Observation.createNotStarted(name, observationRegistry)
                .observe(operation);
    }

}
