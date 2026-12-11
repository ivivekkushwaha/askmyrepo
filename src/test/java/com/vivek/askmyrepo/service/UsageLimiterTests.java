package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.RateLimitedException;
import com.vivek.askmyrepo.plan.Plan;
import com.vivek.askmyrepo.plan.PlanLimits;
import com.vivek.askmyrepo.plan.PlanService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UsageLimiterTests {

    @Test
    void adminIsNeverBlockedAndNeverIncrementsOrDecrementsCounters() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LimitProperties props = new LimitProperties(15, 5, 100, 50, List.of("999", " 1001 "));
        UsageLimiter limiter = new UsageLimiter(jdbc, props);

        assertTrue(limiter.isAdmin("999"));
        assertTrue(limiter.isAdmin("1001"));
        assertFalse(limiter.isAdmin("42"));

        assertDoesNotThrow(() -> limiter.check("ask", "999", 0, 0));
        assertDoesNotThrow(() -> limiter.check("index", "1001", 0, 0));
        limiter.refund("ask", "999");

        verifyNoInteractions(jdbc);
    }

    @Test
    void freeUserBlockedAfter15AsksWithUpgradeMessage() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LimitProperties props = new LimitProperties(15, 5, 100, 50, List.of("999"));
        PlanService planService = mock(PlanService.class);
        when(planService.effectivePlan("42")).thenReturn(Plan.FREE);
        when(planService.limitsFor(Plan.FREE)).thenReturn(new PlanLimits(15, 5));
        when(planService.limitsFor(Plan.PRO)).thenReturn(new PlanLimits(50, 10));
        UsageLimiter limiter = new UsageLimiter(jdbc, props, planService);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String globalKey = today + ":ask:global";
        String userKey = today + ":ask:42";

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(globalKey), eq(today)))
                .thenReturn(15, 16);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(userKey), eq(today)))
                .thenReturn(15, 16);

        assertDoesNotThrow(() -> limiter.check("ask", "42", 15, 100));

        RateLimitedException ex = assertThrows(
                RateLimitedException.class,
                () -> limiter.check("ask", "42", 15, 100));
        assertEquals("You've used your 15 free asks for today. Upgrade to Pro for 50 a day.", ex.getMessage());

        verify(jdbc).update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", userKey);
        verify(jdbc).update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", globalKey);
    }

    @Test
    void proUserAllowedUpTo50AsksAndBlockedAt51() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LimitProperties props = new LimitProperties(15, 5, 100, 50, List.of("999"));
        PlanService planService = mock(PlanService.class);
        when(planService.effectivePlan("77")).thenReturn(Plan.PRO);
        when(planService.limitsFor(Plan.PRO)).thenReturn(new PlanLimits(50, 10));
        UsageLimiter limiter = new UsageLimiter(jdbc, props, planService);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String globalKey = today + ":ask:global";
        String userKey = today + ":ask:77";

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(globalKey), eq(today)))
                .thenReturn(50, 51);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(userKey), eq(today)))
                .thenReturn(50, 51);

        assertDoesNotThrow(() -> limiter.check("ask", "77", 15, 100));

        RateLimitedException ex = assertThrows(
                RateLimitedException.class,
                () -> limiter.check("ask", "77", 15, 100));
        assertEquals("You've used your 50 Pro asks for today.", ex.getMessage());

        verify(jdbc).update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", userKey);
        verify(jdbc).update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", globalKey);
    }

    @Test
    void normalUserIsBlockedWhenGlobalCapExceededAndUndoesGlobalIncrement() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LimitProperties props = new LimitProperties(15, 5, 10, 50, List.of("999"));
        PlanService planService = mock(PlanService.class);
        when(planService.effectivePlan("42")).thenReturn(Plan.FREE);
        when(planService.limitsFor(Plan.FREE)).thenReturn(new PlanLimits(15, 5));
        UsageLimiter limiter = new UsageLimiter(jdbc, props, planService);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String globalKey = today + ":index:global";
        String userKey = today + ":index:42";

        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(globalKey), eq(today)))
                .thenReturn(11);

        assertThrows(RateLimitedException.class, () -> limiter.check("index", "42", 5, 10));

        verify(jdbc).update("UPDATE usage_counter SET used = GREATEST(used - 1, 0) WHERE id = ?", globalKey);
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), eq(userKey), eq(today));
    }
}
