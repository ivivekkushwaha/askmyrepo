package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.exception.RateLimitedException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

@Component
public class UsageLimiter {
    private final Map<String, Integer> counts = new HashMap<>();
    private LocalDate day = LocalDate.now(ZoneOffset.UTC);

    public synchronized void check(String action, String userId, int userLimit, int globalLimit) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(day)) {      // new day: reset everything
            counts.clear();
            day = today;
        }
        String userKey = action + ":" + userId;
        String globalKey = action + ":global";

        if (counts.getOrDefault(globalKey, 0) >= globalLimit) {
            throw new RateLimitedException("AskMyRepo has reached its free daily capacity. Please try again tomorrow.");
        }
        if (counts.getOrDefault(userKey, 0) >= userLimit) {
            throw new RateLimitedException("You've used your " + userLimit + " free " + action
                    + "s for today. Please come back tomorrow.");
        }
        counts.merge(userKey, 1, Integer::sum);
        counts.merge(globalKey, 1, Integer::sum);
    }

    public synchronized int used(String action, String userId) {
        if (!LocalDate.now(ZoneOffset.UTC).equals(day)) return 0;
        return counts.getOrDefault(action + ":" + userId, 0);
    }
}