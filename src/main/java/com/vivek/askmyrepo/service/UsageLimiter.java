package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.RateLimitedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
@Component
public class UsageLimiter {
    private final JdbcTemplate jdbc;
    private final LimitProperties props;

    public UsageLimiter(JdbcTemplate jdbc, LimitProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    public boolean isAdmin(String userId) {
        return props.adminIds() != null && props.adminIds().contains(userId);
    }

    public void check(String action, String userId, int userLimit, int globalLimit) {
        String globalKey = key(action, "global");

        int g = increment(globalKey);
        if (g > globalLimit) {
            decrement(globalKey);
            throw new RateLimitedException("AskMyRepo has reached its free daily capacity. Please try again tomorrow.");
        }
        if (isAdmin(userId)) return;           // admins skip the per-user limit

        String userKey = key(action, userId);
        int u = increment(userKey);
        if (u > userLimit) {
            decrement(userKey);
            decrement(globalKey);
            throw new RateLimitedException("You've used your " + userLimit + " free " + action
                    + "s for today. Please come back tomorrow.");
        }
    }

    public int used(String action, String userId) {
        List<Integer> r = jdbc.queryForList(
                "SELECT used FROM usage_counter WHERE id = ?", Integer.class, key(action, userId));
        return r.isEmpty() ? 0 : r.get(0);
    }

    public void refund(String action, String userId) {
        decrement(key(action, "global"));
        if (!isAdmin(userId)) {
            decrement(key(action, userId));
        }
    }

    private String key(String action, String who) {
        return LocalDate.now(ZoneOffset.UTC) + ":" + action + ":" + who;
    }

    private int increment(String id) {
        Integer count =  jdbc.queryForObject("""
                INSERT INTO usage_counter (id, day, used) VALUES (?, ?, 1)
                ON CONFLICT (id) DO UPDATE SET used = usage_counter.used + 1
                RETURNING used
                """, Integer.class, id, LocalDate.now(ZoneOffset.UTC));
        return count != null ? count : 0;
    }

    private void decrement(String id) {
        jdbc.update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", id);
    }
}