package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.traffic.RedisFailureStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "traffic-control.failure-handling")
public class FailureHandlingProperties {

    private RedisFailureStrategy redisStrategy = RedisFailureStrategy.FAIL_CLOSED;

    public RedisFailureStrategy getRedisStrategy() {
        return redisStrategy;
    }

    public void setRedisStrategy(RedisFailureStrategy redisStrategy) {
        this.redisStrategy = redisStrategy;
    }
}
