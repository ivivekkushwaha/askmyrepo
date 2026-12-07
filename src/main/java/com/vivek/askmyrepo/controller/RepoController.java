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
import com.vivek.askmyrepo.repository.ChatMessageRepository;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import com.vivek.askmyrepo.service.AskService;
import com.vivek.askmyrepo.service.IndexService;
import com.vivek.askmyrepo.service.UsageLimiter;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RepoController {
    private final AskService askService;
    private final IndexService indexService;
    private final IndexStatusStore status;
    private final UsageLimiter limiter;
    private final LimitProperties limits;
    private final IndexedRepoRepository indexedRepoRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;

    public RepoController(
            IndexService indexService,
            AskService askService,
            IndexStatusStore status,
            UsageLimiter limiter,
            LimitProperties limits,
            IndexedRepoRepository indexedRepoRepository,
            ChatMessageRepository chatMessageRepository,
            ObjectMapper objectMapper) {
        this.indexService = indexService;
        this.askService = askService;
        this.status = status;
        this.limiter = limiter;
        this.limits = limits;
        this.indexedRepoRepository = indexedRepoRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/repos/index")
    ResponseEntity<IndexStatus> index(@RequestBody IndexRequest req,
                                      @AuthenticationPrincipal OAuth2User user) {
        RepoRef ref = RepoRef.parse(req.repoUrl());
        if (status.isRunning(ref.key())) {
            return ResponseEntity.ok(status.get(ref.key()));
        }
        String uid = userId(user);
        limiter.check("index", uid, limits.indexesPerUser(), limits.indexesGlobal());

        IndexStatus queued = new IndexStatus(IndexState.QUEUED, 0, 0, "Queued");
        status.set(ref.key(), queued);
        indexService.indexAsync(uid, req.repoUrl(), ref);
        return ResponseEntity.accepted().body(queued);
    }

    @PostMapping("/ask")
    AskResponse ask(@RequestBody AskRequest req, @AuthenticationPrincipal OAuth2User user) {
        if (req.question() == null || req.question().isBlank() || req.question().length() > 500) {
            throw new BadRequestException("Question must be between 1 and 500 characters.");
        }
        RepoRef ref = RepoRef.parse(req.repoUrl());
        String uid = userId(user);
        limiter.check("ask", uid, limits.asksPerUser(), limits.asksGlobal());
        return askService.ask(uid, ref.owner(), ref.repo(), req.question());
    }

    @GetMapping("/repos")
    List<IndexedRepo> listRepos(@AuthenticationPrincipal OAuth2User user) {
        return indexedRepoRepository.findByUserIdOrderByUpdatedAtDesc(userId(user));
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
                    return new IndexStatus(state, chunks, chunks, repo.getStatus());
                })
                .orElseThrow(() -> new NotFoundException("This repo has not been indexed yet."));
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

    public record SavedMessageResponse(
            Long id,
            String question,
            String answer,
            List<Source> sources,
            String createdAt) {}
}