package com.yashdotdev.distributed_traffic_control.config;

import com.yashdotdev.distributed_traffic_control.traffic.RedisFailureStrategy;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "traffic-control.failure-handling")
public class FailureHandlingProperties {

    private RedisFailureStrategy redisStrategy = RedisFailureStrategy.FAIL_CLOSED;
}