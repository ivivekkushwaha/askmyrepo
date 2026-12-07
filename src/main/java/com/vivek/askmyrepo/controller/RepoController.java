package com.vivek.askmyrepo.controller;

import com.vivek.askmyrepo.dto.AskRequest;
import com.vivek.askmyrepo.dto.AskResponse;
import com.vivek.askmyrepo.dto.IndexRequest;
import com.vivek.askmyrepo.dto.LimitProperties;
import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.IndexState;
import com.vivek.askmyrepo.ingest.IndexStatus;
import com.vivek.askmyrepo.ingest.IndexStatusStore;
import com.vivek.askmyrepo.ingest.RepoRef;
import com.vivek.askmyrepo.service.AskService;
import com.vivek.askmyrepo.service.IndexService;
import com.vivek.askmyrepo.service.UsageLimiter;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class RepoController {
    private final AskService askService;
    private final IndexService indexService;
    private final IndexStatusStore status;
    private final UsageLimiter limiter;
    private final LimitProperties limits;


    public RepoController(IndexService indexService, AskService askService, IndexStatusStore status, UsageLimiter limiter, LimitProperties limits) {
        this.indexService = indexService;
        this.askService = askService;
        this.status = status;
        this.limiter = limiter;
        this.limits = limits;
    }



    @PostMapping("/repos/index")
    ResponseEntity<IndexStatus> index(@RequestBody IndexRequest req,
                                      @AuthenticationPrincipal OAuth2User user) {
        RepoRef ref = RepoRef.parse(req.repoUrl());
        if (status.isRunning(ref.key())) {
            return ResponseEntity.ok(status.get(ref.key()));   // no charge for joining a running job
        }
        limiter.check("index", userId(user), limits.indexesPerUser(), limits.indexesGlobal());

        IndexStatus queued = new IndexStatus(IndexState.QUEUED, 0, 0, "Queued");
        status.set(ref.key(), queued);
        indexService.indexAsync(ref);
        return ResponseEntity.accepted().body(queued);
    }

    @PostMapping("/ask")
    AskResponse ask(@RequestBody AskRequest req, @AuthenticationPrincipal OAuth2User user) {
        if (req.question() == null || req.question().isBlank() || req.question().length() > 500) {
            throw new BadRequestException("Question must be between 1 and 500 characters.");
        }
        RepoRef ref = RepoRef.parse(req.repoUrl());
        limiter.check("ask", userId(user), limits.asksPerUser(), limits.asksGlobal());
        return askService.ask(ref.owner(), ref.repo(), req.question());
    }

    private String userId(OAuth2User user) {
        return String.valueOf((Object) user.getAttribute("id"));
    }

    @GetMapping("/repos/status")
    IndexStatus status(@RequestParam String repoUrl) {
        RepoRef ref = RepoRef.parse(repoUrl);
        IndexStatus s = status.get(ref.key());
        if (s == null) throw new NotFoundException("This repo has not been indexed yet.");
        return s;
    }

    @GetMapping("/me")
    Map<String, Object> me(@AuthenticationPrincipal OAuth2User user) {
        String uid = userId(user);
        return Map.of(
                "id", user.getAttribute("id"),
                "login", user.getAttribute("login"),
                "avatar", user.getAttribute("avatar_url"),
                "asksLeft", limits.asksPerUser() - limiter.used("ask", uid),
                "indexesLeft", limits.indexesPerUser() - limiter.used("index", uid));
    }

}
