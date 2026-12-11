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
            updateExistingRepos(key, IndexState.INDEXING.name(), 0);

            List<Document> chunks = fetcher.fetch(ref.owner(), ref.repo()).stream()
                    .flatMap(f -> chunker.chunk(key, f).stream())
                    .toList();
            if (chunks.isEmpty()) {
                status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, "No supported code files found"));
                updateExistingRepos(key, IndexState.FAILED.name(), 0);
                return;
            }

            if (!indexedRepoRepository.existsByRepoKey(key)) {
                status.delete(key);
                return;
            }

            vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());

            int total = chunks.size(), batchSize = 20;
            for (int i = 0; i < total; i += batchSize) {
                if (!indexedRepoRepository.existsByRepoKey(key)) {
                    vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());
                    status.delete(key);
                    return;
                }
                addWithRetry(chunks.subList(i, Math.min(i + batchSize, total)));
                int done = Math.min(i + batchSize, total);
                status.set(key, new IndexStatus(IndexState.INDEXING, done, total, "Embedding code"));
                if (done < total) {
                    Thread.sleep(15_000);
                }
            }

            if (!indexedRepoRepository.existsByRepoKey(key)) {
                vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());
                status.delete(key);
                return;
            }

            status.set(key, new IndexStatus(IndexState.READY, total, total, "Ready"));
            updateExistingRepos(key, IndexState.READY.name(), total);
        } catch (Exception e) {
            log.error("Indexing failed for {}", key, e);
            if (indexedRepoRepository.existsByRepoKey(key)) {
                status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, userMessage(e)));
                updateExistingRepos(key, IndexState.FAILED.name(), 0);
            } else {
                status.delete(key);
            }
        }
    }

    public void saveOrUpdateRepo(String userId, String repoKey, String repoUrl, String repoStatus, int chunkCount) {
        List<IndexedRepo> matching = indexedRepoRepository.findByRepoKey(repoKey);
        boolean foundUser = false;
        for (IndexedRepo existing : matching) {
            existing.markUpdated(repoStatus, chunkCount);
            if (userId.equals(existing.getUserId())) {
                foundUser = true;
            }
        }
        if (!foundUser) {
            matching.add(new IndexedRepo(userId, repoKey, repoUrl, repoStatus, chunkCount));
        }
        indexedRepoRepository.saveAll(matching);
    }

    private void updateExistingRepos(String repoKey, String repoStatus, int chunkCount) {
        List<IndexedRepo> matching = indexedRepoRepository.findByRepoKey(repoKey);
        if (matching.isEmpty()) return;
        for (IndexedRepo existing : matching) {
            existing.markUpdated(repoStatus, chunkCount);
        }
        indexedRepoRepository.saveAll(matching);
    }

    private String userMessage(Exception e) {
        if ((e instanceof NotFoundException || e instanceof BadRequestException) && e.getMessage() != null) {
            return e.getMessage();
        }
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