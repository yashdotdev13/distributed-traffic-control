package com.yashdotdev.distributed_traffic_control.quota;

import com.yashdotdev.distributed_traffic_control.allocation.TrafficControlAlgorithmResolver;
import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicy;
import com.yashdotdev.distributed_traffic_control.policy.TrafficPolicyType;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Clock;
import java.util.List;

public class RedisQuotaCoordinator implements QuotaCoordinator {

    private static final long MAX_SAFE_LUA_INTEGER = 9_007_199_254_740_991L;


    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT =
            new DefaultRedisScript<>("""
                local capacity = tonumber(ARGV[1])
                local refillRate = tonumber(ARGV[2])

                if not capacity or capacity <= 0
                   or not refillRate or refillRate <= 0 then
                    return -1
                end

                local redisTime = redis.call('TIME')
                local now = tonumber(redisTime[1]) * 1000
                    + math.floor(tonumber(redisTime[2]) / 1000)

                local state = redis.call(
                    'HMGET',
                    KEYS[1],
                    'capacity',
                    'consumedCapacity',
                    'lastRefillMillis',
                    'refillRate'
                )

                local previousCapacity = tonumber(state[1])
                local consumedCapacity = tonumber(state[2])
                local lastRefill = tonumber(state[3])
                local previousRefillRate = tonumber(state[4])

                if redis.call('EXISTS', KEYS[1]) == 0 then
                    previousCapacity = capacity
                    consumedCapacity = 0
                    lastRefill = now
                    previousRefillRate = refillRate
                else
                    if not previousCapacity
                       or not consumedCapacity
                       or not lastRefill
                       or not previousRefillRate then
                        return -1
                    end

                    if previousCapacity <= 0
                       or consumedCapacity < 0
                       or lastRefill < 0
                       or previousRefillRate <= 0 then
                        return -1
                    end
                end

                -- Apply capacity changes without granting consumed capacity.
                if capacity ~= previousCapacity then
                    previousCapacity = capacity
                end

                -- Refill using the previously applied refill rate.
                local elapsedSeconds = math.floor(
                    math.max(0, now - lastRefill) / 1000
                )

                if elapsedSeconds > 0 then
                    local tokensToAdd =
                        elapsedSeconds * previousRefillRate

                    consumedCapacity = math.max(
                        0,
                        consumedCapacity - tokensToAdd
                    )

                    lastRefill = now
                end

                -- Apply the new refill rate after the old rate's refill.
                previousRefillRate = refillRate

                -- Calculate available capacity.
                local availableCapacity = math.max(
                    0,
                    capacity - consumedCapacity
                )

                if availableCapacity < 1 then
                    redis.call(
                        'HSET',
                        KEYS[1],
                        'capacity', tostring(capacity),
                        'consumedCapacity', tostring(consumedCapacity),
                        'lastRefillMillis', tostring(lastRefill),
                        'refillRate', tostring(previousRefillRate)
                    )

                    return -1
                end

                -- Consume one token.
                consumedCapacity = consumedCapacity + 1
                availableCapacity = capacity - consumedCapacity

                redis.call(
                    'HSET',
                    KEYS[1],
                    'capacity', tostring(capacity),
                    'consumedCapacity', tostring(consumedCapacity),
                    'lastRefillMillis', tostring(lastRefill),
                    'refillRate', tostring(previousRefillRate)
                )

                return math.floor(availableCapacity)
                """, Long.class);


    private final StringRedisTemplate redisTemplate;
    private final RedisKeyBuilder keyBuilder;
    private final ObservationRegistry observationRegistry;
    private final InMemoryQuotaCoordinator fallbackCoordinator;

    public RedisQuotaCoordinator(
            StringRedisTemplate redisTemplate,
            RedisKeyBuilder keyBuilder,
            Clock clock,
            TrafficControlAlgorithmResolver algorithmResolver,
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
        if (algorithmResolver == null) {
            throw new IllegalArgumentException("algorithmResolver must not be null");
        }

        this.redisTemplate = redisTemplate;
        this.keyBuilder = keyBuilder;
        this.observationRegistry = observationRegistry;
        this.fallbackCoordinator =
                new InMemoryQuotaCoordinator(clock, algorithmResolver);
    }

    @Override
    public QuotaConsumptionResult tryConsume(
            QuotaKey quotaKey,
            TrafficPolicy policy) {

        if (quotaKey == null) {
            throw new IllegalArgumentException("quotaKey must not be null");
        }
        if (policy == null) {
            throw new IllegalArgumentException("policy must not be null");
        }

        if (policy.getType() != TrafficPolicyType.TOKEN_BUCKET) {
            return fallbackCoordinator.tryConsume(quotaKey, policy);
        }

        long capacity = policy.getCapacity();
        long refillRate = policy.getRefillRate();

        if (capacity > MAX_SAFE_LUA_INTEGER
                || refillRate > MAX_SAFE_LUA_INTEGER) {
            throw new IllegalArgumentException(
                    "capacity and refillRate must not exceed "
                            + MAX_SAFE_LUA_INTEGER);
        }

        String redisKey = keyBuilder.tokenBucketKey(quotaKey);

        Long remaining = observe(
                "redis.quota.consume",
                () -> redisTemplate.execute(
                        TOKEN_BUCKET_SCRIPT,
                        List.of(redisKey),
                        String.valueOf(capacity),
                        String.valueOf(refillRate)
                )
        );

        if (remaining == null || remaining < 0) {
            return new QuotaConsumptionResult(false, 0);
        }

        return new QuotaConsumptionResult(true, remaining);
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
