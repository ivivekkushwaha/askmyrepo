package com.vivek.askmyrepo.plan;

import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlanServiceTests {

    private PlanService newService(JdbcTemplate jdbc) {
        LimitProperties limitProps = new LimitProperties(15, 5, 100, 50, List.of("999"));
        PlanProperties planProps = new PlanProperties(
                new PlanProperties.Free(15, 5),
                new PlanProperties.Pro(50, 10, 30, 100));
        return new PlanService(jdbc, limitProps, planProps);
    }

    @Test
    void effectivePlanResolvesAdminProAndExpiredFree() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PlanService service = newService(jdbc);

        assertEquals(Plan.ADMIN, service.effectivePlan("999"));

        when(jdbc.queryForList(contains("expires_at > now()"), eq(Timestamp.class), eq("42")))
                .thenReturn(List.of(Timestamp.from(Instant.now().plus(10, ChronoUnit.DAYS))));
        assertEquals(Plan.PRO, service.effectivePlan("42"));

        // Expired PRO rows are filtered out by expires_at > now(), returning empty -> FREE
        when(jdbc.queryForList(contains("expires_at > now()"), eq(Timestamp.class), eq("88")))
                .thenReturn(List.of());
        assertEquals(Plan.FREE, service.effectivePlan("88"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void grantProExtendsExistingActiveProExpiryAndLogsGrant() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PlanService service = newService(jdbc);

        Instant existingStart = Instant.now().minus(5, ChronoUnit.DAYS);
        Instant existingExpiry = Instant.now().plus(10, ChronoUnit.DAYS);

        when(jdbc.query(contains("FROM user_plan"), any(RowMapper.class), eq("42")))
                .thenAnswer(inv -> {
                    java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
                    when(rs.getString("login")).thenReturn("octocat");
                    when(rs.getTimestamp("starts_at")).thenReturn(Timestamp.from(existingStart));
                    when(rs.getTimestamp("expires_at")).thenReturn(Timestamp.from(existingExpiry));
                    RowMapper<?> mapper = inv.getArgument(1);
                    return List.of(mapper.mapRow(rs, 0));
                });

        PlanService.ActiveProUser result = service.grantPro("42", "octocat", 30, "999", "manual", "UPI");

        ArgumentCaptor<Timestamp> expiresCaptor = ArgumentCaptor.forClass(Timestamp.class);
        verify(jdbc).update(
                contains("INSERT INTO user_plan"),
                eq("42"),
                eq("octocat"),
                eq(Timestamp.from(existingStart)),
                expiresCaptor.capture());

        Instant expectedExpiry = existingExpiry.plus(30, ChronoUnit.DAYS);
        assertEquals(expectedExpiry, expiresCaptor.getValue().toInstant());
        assertEquals(expectedExpiry.toString(), result.expiresAt());
        assertTrue(result.daysLeft() >= 39 && result.daysLeft() <= 40);

        verify(jdbc).update(
                contains("INSERT INTO plan_grant_log"),
                eq("42"),
                eq("octocat"),
                eq(30),
                eq("999"),
                eq("manual"),
                eq("UPI"));
    }

    @Test
    void grantProValidatesDaysAndNote() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PlanService service = newService(jdbc);

        assertThrows(BadRequestException.class, () -> service.grantPro("42", "octocat", 0, "999", "manual", null));
        assertThrows(BadRequestException.class, () -> service.grantPro("42", "octocat", 366, "999", "manual", null));
        assertThrows(BadRequestException.class, () -> service.grantPro("42", "octocat", 30, "999", "manual", "a".repeat(301)));
    }

    @Test
    void revokeDeletesUserPlanLogsRevokeAndReturnsUserToFree() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PlanService service = newService(jdbc);

        when(jdbc.queryForList(contains("SELECT login FROM user_plan"), eq(String.class), eq("42")))
                .thenReturn(List.of("octocat"));
        when(jdbc.update(eq("DELETE FROM user_plan WHERE user_id = ?"), eq("42"))).thenReturn(1);

        PlanService.RevokeResult res = service.revoke("42", "999", "cancelled");
        assertTrue(res.revoked());
        assertEquals("42", res.userId());
        assertEquals("octocat", res.login());

        verify(jdbc).update(
                contains("INSERT INTO plan_grant_log"),
                eq("42"),
                eq("octocat"),
                eq("999"),
                eq("cancelled"));

        when(jdbc.queryForList(contains("expires_at > now()"), eq(Timestamp.class), eq("42")))
                .thenReturn(List.of());
        assertEquals(Plan.FREE, service.effectivePlan("42"));

        when(jdbc.update(eq("DELETE FROM user_plan WHERE user_id = ?"), eq("99999"))).thenReturn(0);
        assertThrows(NotFoundException.class, () -> service.revoke("99999", "999", null));
    }
}
