package com.vivek.askmyrepo.dto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "askmyrepo.limits")
public record LimitProperties(
        int asksPerUser,
        int indexesPerUser,
        int asksGlobal,
        int indexesGlobal,
        List<String>adminIds
) {}