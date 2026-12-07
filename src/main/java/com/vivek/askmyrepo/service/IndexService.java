package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.exception.BadRequestException;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class IndexService {
    private final GithubFetcher fetcher;
    private final CodeChunker chunker;
    private final VectorStore vectorStore;
    private final IndexStatusStore status;
    private static final Logger log = LoggerFactory.getLogger(IndexService.class);

    public IndexService(GithubFetcher fetcher, CodeChunker chunker, VectorStore vectorStore, IndexStatusStore status) {
        this.fetcher = fetcher;
        this.chunker = chunker;
        this.vectorStore = vectorStore;
        this.status = status;

    }

    @Async
    public void indexAsync(RepoRef ref) {
        String key = ref.key();
        try {
            status.set(key, new IndexStatus(IndexState.INDEXING, 0, 0, "Downloading repo"));
            vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());

            List<Document> chunks = fetcher.fetch(ref.owner(), ref.repo()).stream()
                    .flatMap(f -> chunker.chunk(key, f).stream())
                    .toList();
            if (chunks.isEmpty()) {
                status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, "No supported code files found"));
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
        } catch (Exception e) {
            log.error("Indexing failed for {}", key, e);
            status.set(key, new IndexStatus(IndexState.FAILED, 0, 0, userMessage(e)));
        }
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