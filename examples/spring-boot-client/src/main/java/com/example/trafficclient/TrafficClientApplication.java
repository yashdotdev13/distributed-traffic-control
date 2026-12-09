package com.example.trafficclient;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TrafficClientApplication {

    public static void main(String[] args) {
        SpringApplication.run(TrafficClientApplication.class, args);
    }
}
