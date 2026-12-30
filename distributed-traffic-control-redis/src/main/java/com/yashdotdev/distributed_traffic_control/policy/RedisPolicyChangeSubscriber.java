package com.yashdotdev.distributed_traffic_control.policy;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;

public class RedisPolicyChangeSubscriber implements MessageListener {

    private final JsonMapper objectMapper;
    private final PolicyChangeListener policyChangeListener;

    public RedisPolicyChangeSubscriber(
            JsonMapper objectMapper,
            PolicyChangeListener policyChangeListener
    ) {
        this.objectMapper = Objects.requireNonNull(objectMapper);
        this.policyChangeListener = Objects.requireNonNull(policyChangeListener);
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            PolicyChangeEvent event = objectMapper.readValue(
                    message.getBody(),
                    PolicyChangeEvent.class
            );

            policyChangeListener.onPolicyChange(event);
        }
        catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Failed to deserialize policy change event",
                    exception
            );
        }
    }
}