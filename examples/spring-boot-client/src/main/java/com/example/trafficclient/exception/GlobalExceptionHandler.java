package com.example.trafficclient.exception;

import com.example.trafficclient.service.TrafficRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(TrafficRejectedException.class)
    public ResponseEntity<String> handleTrafficRejected(
            TrafficRejectedException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(exception.getMessage());
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<String> handleServiceUnavailable(
            ResourceAccessException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("Traffic control service is unavailable.");
    }

    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<String> handleClientError(
            RestClientException exception) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body("Traffic control service returned an invalid response.");
    }

}
