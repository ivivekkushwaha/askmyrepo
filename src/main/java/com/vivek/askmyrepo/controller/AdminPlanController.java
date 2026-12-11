package com.vivek.askmyrepo.controller;

import com.vivek.askmyrepo.exception.ForbiddenException;
import com.vivek.askmyrepo.plan.GithubUserResolver;
import com.vivek.askmyrepo.plan.PlanService;
import com.vivek.askmyrepo.service.UsageLimiter;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/admin/plans")
public class AdminPlanController {
    private static final int RECENT_LOGS_LIMIT = 20;

    private final UsageLimiter limiter;
    private final PlanService planService;
    private final GithubUserResolver githubUserResolver;

    public AdminPlanController(
            UsageLimiter limiter,
            PlanService planService,
            GithubUserResolver githubUserResolver) {
        this.limiter = limiter;
        this.planService = planService;
        this.githubUserResolver = githubUserResolver;
    }

    @GetMapping
    AdminPlansResponse list(@AuthenticationPrincipal OAuth2User user) {
        requireAdmin(user);
        return new AdminPlansResponse(
                planService.listActiveProUsers(),
                planService.recentLogs(RECENT_LOGS_LIMIT));
    }

    @PostMapping("/grant")
    PlanService.ActiveProUser grant(
            @RequestBody(required = false) GrantPlanRequest req,
            @AuthenticationPrincipal OAuth2User user) {
        String adminId = requireAdmin(user);
        GithubUserResolver.ResolvedUser target = githubUserResolver.resolve(req == null ? null : req.user());
        return planService.grantPro(
                target.userId(),
                target.login(),
                req == null ? null : req.days(),
                adminId,
                "manual",
                req == null ? null : req.note());
    }

    @PostMapping("/revoke")
    PlanService.RevokeResult revoke(
            @RequestBody(required = false) RevokePlanRequest req,
            @AuthenticationPrincipal OAuth2User user) {
        String adminId = requireAdmin(user);
        GithubUserResolver.ResolvedUser target = githubUserResolver.resolve(req == null ? null : req.user());
        return planService.revoke(
                target.userId(),
                adminId,
                req == null ? null : req.note());
    }

    private String requireAdmin(OAuth2User user) {
        String uid = String.valueOf((Object) user.getAttribute("id"));
        if (!limiter.isAdmin(uid)) {
            throw new ForbiddenException("Admin access required.");
        }
        return uid;
    }

    public record GrantPlanRequest(String user, Integer days, String note) {}

    public record RevokePlanRequest(String user, String note) {}

    public record AdminPlansResponse(
            List<PlanService.ActiveProUser> activeProUsers,
            List<PlanService.PlanGrantLogEntry> recentLogs) {}
}
