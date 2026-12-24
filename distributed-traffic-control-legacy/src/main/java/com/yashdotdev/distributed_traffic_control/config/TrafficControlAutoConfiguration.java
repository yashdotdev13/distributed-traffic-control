package com.yashdotdev.distributed_traffic_control.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@Import(TrafficControlConfiguration.class)
public class TrafficControlAutoConfiguration {
}