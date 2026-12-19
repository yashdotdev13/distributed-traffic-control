package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;

public class RedisPolicyChangePublisher implements PolicyChangePublisher {

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper objectMapper;
    private final RedisKeyBuilder redisKeyBuilder;

    public RedisPolicyChangePublisher(
            StringRedisTemplate redisTemplate,
            JsonMapper objectMapper,
            RedisKeyBuilder redisKeyBuilder
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate);
        this.objectMapper = Objects.requireNonNull(objectMapper);
        this.redisKeyBuilder = Objects.requireNonNull(redisKeyBuilder);
    }

    @Override
    public void publish(PolicyChangeEvent event) {
        try {
            String message = objectMapper.writeValueAsString(event);

            redisTemplate.convertAndSend(
                    redisKeyBuilder.policyChangesChannel(),
                    message
            );
        }
        catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Failed to serialize policy change event",
                    exception
            );
        }
    }
}
