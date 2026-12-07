package com.vivek.askmyrepo.ingest;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "askmyrepo.ingest")
public record IngestProperties(
        int maxFiles,
        long maxFileBytes,
        long maxTotalBytes) {}