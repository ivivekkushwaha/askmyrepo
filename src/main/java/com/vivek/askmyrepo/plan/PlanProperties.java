package com.vivek.askmyrepo.plan;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "askmyrepo.plans")
public record PlanProperties(Free free, Pro pro) {
    public record Free(int asksPerDay, int indexesPerDay) {}
    public record Pro(int asksPerDay, int indexesPerDay, int durationDays, int priceInr) {}
}
