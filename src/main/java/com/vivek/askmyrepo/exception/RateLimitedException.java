package com.vivek.askmyrepo.exception;

public class RateLimitedException extends RuntimeException {
    public RateLimitedException(String msg) { super(msg); }
}