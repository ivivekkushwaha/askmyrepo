package com.vivek.askmyrepo.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vivek.askmyrepo.dto.*;
import com.vivek.askmyrepo.entity.ChatMessage;
import com.vivek.askmyrepo.entity.IndexedRepo;
import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.IndexState;
import com.vivek.askmyrepo.ingest.IndexStatus;
import com.vivek.askmyrepo.ingest.IndexStatusStore;
import com.vivek.askmyrepo.ingest.RepoRef;
import com.vivek.askmyrepo.plan.Plan;
import com.vivek.askmyrepo.plan.PlanLimits;
import com.vivek.askmyrepo.plan.PlanService;
import com.vivek.askmyrepo.repository.ChatMessageRepository;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import com.vivek.askmyrepo.service.AskService;
import com.vivek.askmyrepo.service.IndexService;
import com.vivek.askmyrepo.service.RepoDeleteService;
import com.vivek.askmyrepo.service.UsageLimiter;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RepoController {
    private final AskService askService;
    private final IndexService indexService;
    private final RepoDeleteService repoDeleteService;
    private final IndexStatusStore status;
    private final UsageLimiter limiter;
    private final LimitProperties limits;
    private final PlanService planService;
    private final IndexedRepoRepository indexedRepoRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;

    public RepoController(
            IndexService indexService,
            AskService askService,
            RepoDeleteService repoDeleteService,
            IndexStatusStore status,
            UsageLimiter limiter,
            LimitProperties limits,
            PlanService planService,
            IndexedRepoRepository indexedRepoRepository,
            ChatMessageRepository chatMessageRepository,
            ObjectMapper objectMapper) {
        this.indexService = indexService;
        this.askService = askService;
        this.repoDeleteService = repoDeleteService;
        this.status = status;
        this.limiter = limiter;
        this.limits = limits;
        this.planService = planService;
        this.indexedRepoRepository = indexedRepoRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/ping")
    Map<String, String> ping() {
        return Map.of("status", "ok");
    }

    @PostMapping("/repos/index")
    ResponseEntity<IndexStatus> index(@RequestBody(required = false) IndexRequest req,
                                      @AuthenticationPrincipal OAuth2User user) {
        RepoRef ref = RepoRef.parse(req == null ? null : req.repoUrl());
        String key = ref.key();
        String canonicalUrl = ref.canonicalUrl();
        String uid = userId(user);

        if (status.isRunning(key)) {
            IndexStatus current = status.get(key);
            if (current == null) {
                current = new IndexStatus(IndexState.QUEUED, 0, 0, "Queued");
            }
            indexService.saveOrUpdateRepo(uid, key, canonicalUrl, current.state().name(), current.done());
            return ResponseEntity.ok(current);      // joining a running job costs nothing
        }
        limiter.check("index", uid, limits.indexesPerUser(), limits.indexesGlobal());

        if (!status.tryStart(key)) {                         // someone started it a moment ago
            IndexStatus current = status.get(key);
            if (current == null) {
                current = new IndexStatus(IndexState.QUEUED, 0, 0, "Queued");
            }
            indexService.saveOrUpdateRepo(uid, key, canonicalUrl, current.state().name(), current.done());
            return ResponseEntity.ok(current);
        }
        indexService.saveOrUpdateRepo(uid, key, canonicalUrl, IndexState.QUEUED.name(), 0);
        indexService.indexAsync(uid, canonicalUrl, ref);
        IndexStatus initial = status.get(key);
        return ResponseEntity.accepted().body(
                initial != null ? initial : new IndexStatus(IndexState.QUEUED, 0, 0, "Queued"));
    }

    @PostMapping("/ask")
    AskResponse ask(@RequestBody(required = false) AskRequest req,
                    @AuthenticationPrincipal OAuth2User user) {
        String question = req == null || req.question() == null ? null : req.question().trim();
        if (question == null || question.isEmpty() || question.length() > 500) {
            throw new BadRequestException("Question must be between 1 and 500 characters.");
        }
        RepoRef ref = RepoRef.parse(req.repoUrl());
        String uid = userId(user);
        if (!isRepoReady(uid, ref.key())) {
            throw new BadRequestException("Please index this repository before asking questions.");
        }
        limiter.check("ask", uid, limits.asksPerUser(), limits.asksGlobal());
        try {
            return askService.ask(uid, ref.owner(), ref.repo(), question);
        } catch (RuntimeException e) {
            limiter.refund("ask", uid);
            throw e;
        }
    }

    @GetMapping("/repos")
    List<IndexedRepo> listRepos(@AuthenticationPrincipal OAuth2User user) {
        return indexedRepoRepository.findByUserIdOrderByUpdatedAtDesc(userId(user));
    }

    @DeleteMapping("/repos")
    DeleteRepoResponse deleteRepo(
            @RequestParam(required = false) String repoUrl,
            @RequestBody(required = false) IndexRequest req,
            @AuthenticationPrincipal OAuth2User user) {
        String targetUrl = (repoUrl != null && !repoUrl.isBlank())
                ? repoUrl
                : (req != null ? req.repoUrl() : null);
        RepoRef ref = RepoRef.parse(targetUrl);
        repoDeleteService.deleteRepo(userId(user), ref);
        return new DeleteRepoResponse(true, ref.key(), ref.canonicalUrl());
    }

    @GetMapping("/repos/messages")
    List<SavedMessageResponse> messages(@RequestParam String repoUrl,
                                        @AuthenticationPrincipal OAuth2User user) {
        RepoRef ref = RepoRef.parse(repoUrl);
        return chatMessageRepository
                .findByUserIdAndRepoKeyOrderByCreatedAtAsc(userId(user), ref.key())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @GetMapping("/repos/status")
    IndexStatus status(@RequestParam String repoUrl,
                       @AuthenticationPrincipal OAuth2User user) {
        RepoRef ref = RepoRef.parse(repoUrl);
        IndexStatus s = status.get(ref.key());
        if (s != null) {
            return s;
        }

        return indexedRepoRepository.findByUserIdAndRepoKey(userId(user), ref.key())
                .map(repo -> {
                    IndexState state;
                    try {
                        state = IndexState.valueOf(repo.getStatus());
                    } catch (Exception ignored) {
                        state = IndexState.READY;
                    }
                    int chunks = Math.max(0, repo.getChunkCount());
                    return switch (state) {
                        case READY -> new IndexStatus(IndexState.READY, chunks, chunks, "Saved index is ready.");
                        case FAILED -> new IndexStatus(IndexState.FAILED, 0, 0, "The saved index failed. Try indexing again.");
                        case QUEUED, INDEXING -> new IndexStatus(IndexState.FAILED, 0, 0, "Live status is unavailable. Index again to restart.");
                    };
                })
                .orElseThrow(() -> new NotFoundException("This repo has not been indexed yet."));
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal OAuth2User user) {
        String uid = userId(user);
        Plan plan = planService.effectivePlan(uid);
        boolean unlimited = plan == Plan.ADMIN;
        PlanLimits planLimits = planService.limitsFor(plan);
        int asksLimit = planLimits.asksPerDay();
        int indexesLimit = planLimits.indexesPerDay();
        int asksLeft = unlimited ? -1 : Math.max(0, asksLimit - limiter.used("ask", uid));
        int indexesLeft = unlimited ? -1 : Math.max(0, indexesLimit - limiter.used("index", uid));
        String planExpiresAt = plan == Plan.PRO
                ? planService.activeProExpiry(uid).map(Instant::toString).orElse(null)
                : null;
        return new MeResponse(
                user.getAttribute("id"),
                user.getAttribute("login"),
                user.getAttribute("avatar_url"),
                plan.name(),
                planExpiresAt,
                unlimited,
                asksLimit,
                indexesLimit,
                asksLeft,
                indexesLeft,
                planService.proPriceInr(),
                planService.defaultProDays(),
                planService.freeAsksPerDay(),
                planService.freeIndexesPerDay(),
                planService.proAsksPerDay(),
                planService.proIndexesPerDay()
        );
    }

    private boolean isRepoReady(String uid, String repoKey) {
        IndexStatus s = status.get(repoKey);
        if (s != null) {
            return s.state() == IndexState.READY;
        }
        return indexedRepoRepository.findByUserIdAndRepoKey(uid, repoKey)
                .map(repo -> IndexState.READY.name().equals(repo.getStatus()))
                .orElse(false);
    }

    private SavedMessageResponse toResponse(ChatMessage msg) {
        List<Source> parsedSources = List.of();
        if (msg.getSourcesJson() != null && !msg.getSourcesJson().isBlank()) {
            try {
                parsedSources = objectMapper.readValue(
                        msg.getSourcesJson(), new TypeReference<List<Source>>() {});
            } catch (Exception ignored) {
                parsedSources = List.of();
            }
        }
        return new SavedMessageResponse(
                msg.getId(),
                msg.getQuestion(),
                msg.getAnswer(),
                parsedSources,
                msg.getCreatedAt().toString());
    }

    private String userId(OAuth2User user) {
        return String.valueOf((Object) user.getAttribute("id"));
    }

    public record DeleteRepoResponse(
            boolean deleted,
            String repoKey,
            String repoUrl) {}

    public record MeResponse(
            Object id,
            String login,
            String avatar,
            String plan,
            String planExpiresAt,
            boolean unlimited,
            int asksLimit,
            int indexesLimit,
            int asksLeft,
            int indexesLeft,
            int proPriceInr,
            int proDurationDays,
            int freeAsksLimit,
            int freeIndexesLimit,
            int proAsksLimit,
            int proIndexesLimit) {}

    public record SavedMessageResponse(
            Long id,
            String question,
            String answer,
            List<Source> sources,
            String createdAt) {}
}