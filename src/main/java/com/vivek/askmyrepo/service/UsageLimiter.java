package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.RateLimitedException;
import com.vivek.askmyrepo.plan.Plan;
import com.vivek.askmyrepo.plan.PlanProperties;
import com.vivek.askmyrepo.plan.PlanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

@Component
public class UsageLimiter {
    private final JdbcTemplate jdbc;
    private final LimitProperties props;
    private final PlanService planService;

    @Autowired
    public UsageLimiter(JdbcTemplate jdbc, LimitProperties props, PlanService planService) {
        this.jdbc = jdbc;
        this.props = props;
        this.planService = planService;
    }

    public UsageLimiter(JdbcTemplate jdbc, LimitProperties props) {
        this(jdbc, props, new PlanService(
                jdbc,
                props,
                new PlanProperties(
                        new PlanProperties.Free(props.asksPerUser(), props.indexesPerUser()),
                        new PlanProperties.Pro(50, 10, 30, 100))));
    }

    public boolean isAdmin(String userId) {
        return planService.isAdmin(userId);
    }

    public void check(String action, String userId) {
        int globalLimit = "index".equals(action) ? props.indexesGlobal() : props.asksGlobal();
        check(action, userId, 0, globalLimit);
    }

    public void check(String action, String userId, int userLimit, int globalLimit) {
        Plan plan = planService.effectivePlan(userId);
        if (plan == Plan.ADMIN) return;           // admins skip both per-user and global limits

        int effectiveLimit = planService.limitsFor(plan).forAction(action);
        String globalKey = key(action, "global");

        int g = increment(globalKey);
        if (g > globalLimit) {
            decrement(globalKey);
            throw new RateLimitedException("AskMyRepo has reached its free daily capacity. Please try again tomorrow.");
        }

        String userKey = key(action, userId);
        int u = increment(userKey);
        if (u > effectiveLimit) {
            decrement(userKey);
            decrement(globalKey);
            throw new RateLimitedException(limitMessage(plan, action, effectiveLimit));
        }
    }

    private String limitMessage(Plan plan, String action, int effectiveLimit) {
        String noun = "index".equals(action) ? "indexes" : "asks";
        if (plan == Plan.PRO) {
            return "You've used your " + effectiveLimit + " Pro " + noun + " for today.";
        }
        int proLimit = planService.limitsFor(Plan.PRO).forAction(action);
        return "You've used your " + effectiveLimit + " free " + noun + " for today. Upgrade to Pro for "
                + proLimit + " a day.";
    }

    public int used(String action, String userId) {
        List<Integer> r = jdbc.queryForList(
                "SELECT used FROM usage_counter WHERE id = ?", Integer.class, key(action, userId));
        return r.isEmpty() ? 0 : r.get(0);
    }

    public void refund(String action, String userId) {
        if (isAdmin(userId)) return;
        decrement(key(action, "global"));
        decrement(key(action, userId));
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