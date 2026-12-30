package com.yashdotdev.distributed_traffic_control.policy;

import com.yashdotdev.distributed_traffic_control.config.RedisKeyBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class RedisPolicyChangePublisherTest {

    @Test
    void shouldPublishPolicyChangeEventToRedisChannel() throws Exception {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        JsonMapper jsonMapper = mock(JsonMapper.class);
        RedisKeyBuilder redisKeyBuilder = mock(RedisKeyBuilder.class);

        RedisPolicyChangePublisher publisher =
                new RedisPolicyChangePublisher(
                        redisTemplate,
                        jsonMapper,
                        redisKeyBuilder
                );

        PolicyChangeEvent event = new PolicyChangeEvent(
                PolicyChangeType.CREATED,
                PolicyScope.tenant("tenant-123"),
                null,
                "tenant-policy",
                1L,
                Instant.now()
        );

        when(jsonMapper.writeValueAsString(event))
                .thenReturn("{\"changeType\":\"CREATED\"}");

        when(redisKeyBuilder.policyChangesChannel())
                .thenReturn("traffic-control:policies:changes");

        publisher.publish(event);

        verify(redisTemplate).convertAndSend(
                "traffic-control:policies:changes",
                "{\"changeType\":\"CREATED\"}"
        );
    }

    @Test
    void shouldThrowExceptionWhenEventSerializationFails() throws Exception {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        JsonMapper jsonMapper = mock(JsonMapper.class);
        RedisKeyBuilder redisKeyBuilder = mock(RedisKeyBuilder.class);

        RedisPolicyChangePublisher publisher =
                new RedisPolicyChangePublisher(
                        redisTemplate,
                        jsonMapper,
                        redisKeyBuilder
                );

        PolicyChangeEvent event = new PolicyChangeEvent(
                PolicyChangeType.CREATED,
                PolicyScope.tenant("tenant-123"),
                null,
                "tenant-policy",
                1L,
                Instant.now()
        );

        when(jsonMapper.writeValueAsString(event))
                .thenThrow(new tools.jackson.core.JacksonException("Serialization failed") {});

        assertThrows(
                IllegalStateException.class,
                () -> publisher.publish(event)
        );

        verifyNoInteractions(redisTemplate);
    }
}
