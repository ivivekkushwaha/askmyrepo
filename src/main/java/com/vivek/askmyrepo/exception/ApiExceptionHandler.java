package com.vivek.askmyrepo.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    record ErrorBody(String error) {}

    @ExceptionHandler(BadRequestException.class)
    ResponseEntity<ErrorBody> bad(BadRequestException e) {
        return ResponseEntity.badRequest().body(new ErrorBody(e.getMessage()));
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ErrorBody> notFound(NotFoundException e) {
        return ResponseEntity.status(404).body(new ErrorBody(e.getMessage()));
    }

    @ExceptionHandler(RateLimitedException.class)
    ResponseEntity<ErrorBody> limited(RateLimitedException e) {
        return ResponseEntity.status(429).body(new ErrorBody(e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> other(Exception e) {
        log.error("Unexpected error", e);
        return ResponseEntity.status(500).body(new ErrorBody("Something went wrong. Please try again."));
    }
}