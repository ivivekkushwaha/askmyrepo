package com.vivek.askmyrepo.ingest;

public record IndexStatus(IndexState state, int done, int total, String message) {}
