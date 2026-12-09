package com.example.trafficclient.service;

public class TrafficRejectedException extends RuntimeException {

    public TrafficRejectedException(String message) {
        super(message);
    }

}
