package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.entity.IndexedRepo;
import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.*;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class IndexService {
    private final GithubFetcher fetcher;
    private final CodeChunker chunker;
    private final VectorStore vectorStore;
    private final IndexStatusStore status;
    private final IndexedRepoRepository indexedRepoRepository;
    private static final Logger log = LoggerFactory.getLogger(IndexService.class);

    public IndexService(
            GithubFetcher fetcher,
            CodeChunker chunker,
            VectorStore vectorStore,
            IndexStatusStore status,
            IndexedRepoRepository indexedRepoRepository) {
        this.fetcher = fetcher;
        this.chunker = chunker;
        this.vectorStore = vectorStore;
        this.status = status;
        this.indexedRepoRepository = indexedRepoRepository;
    }

    @Async
    public void indexAsync(String userId, String repoUrl, RepoRef ref) {
        String key = ref.key();
        try {
            status.set(key, new IndexStatus(IndexState.INDEXING, 0, 0, "Downloading repo"));
            saveOrUpdateRepo(userId, key, repoUrl, IndexState.INDEXING.name(), 0);

            vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());

            List<Document> chunks = fetcher.fetch(ref.owner(), ref.repo()).stream()
                    .flatMap(f -> chunker.chunk(key, f).stream())
                    .toList();
            if (chunks.isEmpty()) {
                status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, "No supported code files found"));
                saveOrUpdateRepo(userId, key, repoUrl, IndexState.FAILED.name(), 0);
                return;
            }

            int total = chunks.size(), batchSize = 20;
            for (int i = 0; i < total; i += batchSize) {
                addWithRetry(chunks.subList(i, Math.min(i + batchSize, total)));
                int done = Math.min(i + batchSize, total);
                status.set(key, new IndexStatus(IndexState.INDEXING, done, total, "Embedding code"));
                Thread.sleep(15_000);
            }

            status.set(key, new IndexStatus(IndexState.READY, total, total, "Ready"));
            saveOrUpdateRepo(userId, key, repoUrl, IndexState.READY.name(), total);
        } catch (Exception e) {
            log.error("Indexing failed for {}", key, e);
            status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, userMessage(e)));
            saveOrUpdateRepo(userId, key, repoUrl, IndexState.FAILED.name(), 0);
        }
    }

    private void saveOrUpdateRepo(String userId, String repoKey, String repoUrl, String repoStatus, int chunkCount) {
        IndexedRepo entity = indexedRepoRepository.findByUserIdAndRepoKey(userId, repoKey)
                .map(existing -> {
                    existing.markUpdated(repoStatus, chunkCount);
                    return existing;
                })
                .orElseGet(() -> new IndexedRepo(userId, repoKey, repoUrl, repoStatus, chunkCount));
        indexedRepoRepository.save(entity);
    }

    private String userMessage(Exception e) {
        if (e instanceof NotFoundException || e instanceof BadRequestException) return e.getMessage();
        if (isRateLimit(e)) return "The AI service is busy. Please try again in a minute.";
        return "Indexing failed. Please try again.";
    }

    private void addWithRetry(List<Document> batch) throws Exception {
        for (int attempt = 1; ; attempt++) {
            try {
                vectorStore.add(batch);
                return;
            } catch (Exception e) {
                if (!isRateLimit(e) || attempt == 5) throw e;
                Thread.sleep(40_000); // Gemini said "retry in ~35s"
            }
        }
    }

    private boolean isRateLimit(Throwable t) {
        while (t != null) {
            if (t.getMessage() != null && t.getMessage().contains("429")) return true;
            t = t.getCause();
        }
        return false;
    }
}