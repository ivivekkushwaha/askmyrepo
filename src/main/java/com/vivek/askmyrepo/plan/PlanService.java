package com.vivek.askmyrepo.plan;

import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Service
public class PlanService {
    private static final int MAX_DAYS = 365;
    private static final int MAX_NOTE_LENGTH = 300;

    private final JdbcTemplate jdbc;
    private final LimitProperties limitProps;
    private final PlanProperties planProps;

    public PlanService(JdbcTemplate jdbc, LimitProperties limitProps, PlanProperties planProps) {
        this.jdbc = jdbc;
        this.limitProps = limitProps;
        this.planProps = planProps;
    }

    public boolean isAdmin(String userId) {
        return userId != null && limitProps.adminIds() != null
                && limitProps.adminIds().stream().anyMatch(id -> id != null && id.trim().equals(userId));
    }

    public Plan effectivePlan(String userId) {
        if (isAdmin(userId)) {
            return Plan.ADMIN;
        }
        return activeProExpiry(userId).isPresent() ? Plan.PRO : Plan.FREE;
    }

    public Optional<Instant> activeProExpiry(String userId) {
        if (userId == null || userId.isBlank() || isAdmin(userId)) {
            return Optional.empty();
        }
        List<Timestamp> rows = jdbc.queryForList(
                "SELECT expires_at FROM user_plan WHERE user_id = ? AND plan = 'PRO' AND expires_at > now()",
                Timestamp.class,
                userId);
        if (rows.isEmpty() || rows.get(0) == null) {
            return Optional.empty();
        }
        return Optional.of(rows.get(0).toInstant());
    }

    public PlanLimits limitsFor(Plan plan) {
        return switch (plan) {
            case ADMIN -> new PlanLimits(-1, -1);
            case PRO -> new PlanLimits(proAsksPerDay(), proIndexesPerDay());
            case FREE -> new PlanLimits(freeAsksPerDay(), freeIndexesPerDay());
        };
    }

    public int freeAsksPerDay() {
        if (planProps != null && planProps.free() != null && planProps.free().asksPerDay() > 0) {
            return planProps.free().asksPerDay();
        }
        return limitProps.asksPerUser();
    }

    public int freeIndexesPerDay() {
        if (planProps != null && planProps.free() != null && planProps.free().indexesPerDay() > 0) {
            return planProps.free().indexesPerDay();
        }
        return limitProps.indexesPerUser();
    }

    public int proAsksPerDay() {
        return planProps != null && planProps.pro() != null ? planProps.pro().asksPerDay() : 50;
    }

    public int proIndexesPerDay() {
        return planProps != null && planProps.pro() != null ? planProps.pro().indexesPerDay() : 10;
    }

    public int defaultProDays() {
        return planProps != null && planProps.pro() != null && planProps.pro().durationDays() > 0
                ? planProps.pro().durationDays()
                : 30;
    }

    public int proPriceInr() {
        return planProps != null && planProps.pro() != null ? planProps.pro().priceInr() : 100;
    }

    @Transactional
    public ActiveProUser grantPro(
            String userId,
            String login,
            Integer days,
            String grantedBy,
            String source,
            String note) {
        if (userId == null || userId.isBlank()) {
            throw new BadRequestException("Target user ID is required.");
        }
        int effectiveDays = days == null ? defaultProDays() : days;
        if (effectiveDays < 1 || effectiveDays > MAX_DAYS) {
            throw new BadRequestException("Days must be between 1 and " + MAX_DAYS + ".");
        }
        String cleanNote = sanitizeNote(note);
        String cleanSource = (source == null || source.isBlank()) ? "manual" : source.trim();
        String cleanLogin = (login == null || login.isBlank()) ? null : login.trim();
        String actor = (grantedBy == null || grantedBy.isBlank()) ? "system" : grantedBy.trim();

        Instant now = Instant.now();
        List<ExistingPlan> existing = jdbc.query(
                "SELECT login, starts_at, expires_at FROM user_plan WHERE user_id = ? AND plan = 'PRO'",
                (rs, i) -> new ExistingPlan(
                        rs.getString("login"),
                        rs.getTimestamp("starts_at").toInstant(),
                        rs.getTimestamp("expires_at").toInstant()),
                userId);

        Instant startsAt = now;
        Instant expiresAt = now.plus(effectiveDays, ChronoUnit.DAYS);
        String storedLogin = cleanLogin;

        if (!existing.isEmpty()) {
            ExistingPlan current = existing.get(0);
            if (storedLogin == null) {
                storedLogin = current.login();
            }
            if (current.expiresAt().isAfter(now)) {
                startsAt = current.startsAt();
                expiresAt = current.expiresAt().plus(effectiveDays, ChronoUnit.DAYS);
            }
        }

        jdbc.update("""
                INSERT INTO user_plan (user_id, login, plan, starts_at, expires_at, updated_at)
                VALUES (?, ?, 'PRO', ?, ?, now())
                ON CONFLICT (user_id) DO UPDATE
                   SET login = COALESCE(EXCLUDED.login, user_plan.login),
                       plan = EXCLUDED.plan,
                       starts_at = EXCLUDED.starts_at,
                       expires_at = EXCLUDED.expires_at,
                       updated_at = now()
                """,
                userId,
                storedLogin,
                Timestamp.from(startsAt),
                Timestamp.from(expiresAt));

        jdbc.update("""
                INSERT INTO plan_grant_log (user_id, login, plan, days, action, granted_by, source, note)
                VALUES (?, ?, 'PRO', ?, 'GRANT', ?, ?, ?)
                """,
                userId,
                storedLogin,
                effectiveDays,
                actor,
                cleanSource,
                cleanNote);

        return new ActiveProUser(
                userId,
                storedLogin,
                startsAt.toString(),
                expiresAt.toString(),
                daysRemaining(expiresAt, now));
    }

    @Transactional
    public RevokeResult revoke(String userId, String grantedBy, String note) {
        if (userId == null || userId.isBlank()) {
            throw new BadRequestException("Target user ID is required.");
        }
        String cleanNote = sanitizeNote(note);
        String actor = (grantedBy == null || grantedBy.isBlank()) ? "system" : grantedBy.trim();

        List<String> logins = jdbc.queryForList(
                "SELECT login FROM user_plan WHERE user_id = ?",
                String.class,
                userId);
        int deleted = jdbc.update("DELETE FROM user_plan WHERE user_id = ?", userId);
        if (deleted == 0) {
            throw new NotFoundException("No active Pro plan found for this user.");
        }

        String storedLogin = logins.isEmpty() ? null : logins.get(0);
        jdbc.update("""
                INSERT INTO plan_grant_log (user_id, login, plan, days, action, granted_by, source, note)
                VALUES (?, ?, 'PRO', 0, 'REVOKE', ?, 'manual', ?)
                """,
                userId,
                storedLogin,
                actor,
                cleanNote);

        return new RevokeResult(true, userId, storedLogin);
    }

    public List<ActiveProUser> listActiveProUsers() {
        Instant now = Instant.now();
        return jdbc.query("""
                SELECT user_id, login, starts_at, expires_at
                FROM user_plan
                WHERE plan = 'PRO' AND expires_at > now()
                ORDER BY expires_at ASC
                """,
                (rs, i) -> {
                    Instant startsAt = rs.getTimestamp("starts_at").toInstant();
                    Instant expiresAt = rs.getTimestamp("expires_at").toInstant();
                    return new ActiveProUser(
                            rs.getString("user_id"),
                            rs.getString("login"),
                            startsAt.toString(),
                            expiresAt.toString(),
                            daysRemaining(expiresAt, now));
                });
    }

    public List<PlanGrantLogEntry> recentLogs(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        return jdbc.query("""
                SELECT id, user_id, login, plan, days, action, granted_by, source, note, created_at
                FROM plan_grant_log
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """,
                (rs, i) -> new PlanGrantLogEntry(
                        rs.getLong("id"),
                        rs.getString("user_id"),
                        rs.getString("login"),
                        rs.getString("plan"),
                        rs.getInt("days"),
                        rs.getString("action"),
                        rs.getString("granted_by"),
                        rs.getString("source"),
                        rs.getString("note"),
                        rs.getTimestamp("created_at").toInstant().toString()),
                safeLimit);
    }

    private String sanitizeNote(String note) {
        if (note == null) return null;
        String trimmed = note.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new BadRequestException("Note must be " + MAX_NOTE_LENGTH + " characters or fewer.");
        }
        return trimmed;
    }

    private int daysRemaining(Instant expiresAt, Instant now) {
        long seconds = Duration.between(now, expiresAt).toSeconds();
        if (seconds <= 0) return 0;
        return (int) Math.ceil(seconds / 86_400.0);
    }

    private record ExistingPlan(String login, Instant startsAt, Instant expiresAt) {}

    public record ActiveProUser(
            String userId,
            String login,
            String startsAt,
            String expiresAt,
            int daysLeft) {}

    public record RevokeResult(
            boolean revoked,
            String userId,
            String login) {}

    public record PlanGrantLogEntry(
            Long id,
            String userId,
            String login,
            String plan,
            int days,
            String action,
            String grantedBy,
            String source,
            String note,
            String createdAt) {}
}
