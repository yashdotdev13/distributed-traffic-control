package com.yashdotdev.distributed_traffic_control.policy;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.Message;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RedisPolicyChangeSubscriberTest {

    @Test
    void shouldForwardDeserializedEventToListener() throws Exception {
        JsonMapper jsonMapper = mock(JsonMapper.class);
        PolicyChangeListener listener = mock(PolicyChangeListener.class);

        RedisPolicyChangeSubscriber subscriber =
                new RedisPolicyChangeSubscriber(jsonMapper, listener);

        PolicyChangeEvent event = new PolicyChangeEvent(
                PolicyChangeType.CREATED,
                PolicyScope.tenant("tenant-123"),
                null,
                "tenant-policy",
                1L,
                java.time.Instant.now()
        );

        Message message = mock(Message.class);
        byte[] body = "{\"changeType\":\"CREATED\"}".getBytes();

        when(message.getBody()).thenReturn(body);
        when(jsonMapper.readValue(any(byte[].class), eq(PolicyChangeEvent.class)))
                .thenReturn(event);

        subscriber.onMessage(message, null);

        verify(listener).onPolicyChange(event);
    }

    @Test
    void shouldThrowExceptionWhenMessageCannotBeDeserialized() throws Exception {
        JsonMapper jsonMapper = mock(JsonMapper.class);
        PolicyChangeListener listener = mock(PolicyChangeListener.class);

        RedisPolicyChangeSubscriber subscriber =
                new RedisPolicyChangeSubscriber(jsonMapper, listener);

        Message message = mock(Message.class);

        when(message.getBody()).thenReturn("invalid-json".getBytes());

        when(jsonMapper.readValue(any(byte[].class), eq(PolicyChangeEvent.class)))
                .thenThrow(new tools.jackson.core.JacksonException("Invalid JSON") {});

        assertThrows(
                IllegalStateException.class,
                () -> subscriber.onMessage(message, null)
        );

        verifyNoInteractions(listener);
    }
}
