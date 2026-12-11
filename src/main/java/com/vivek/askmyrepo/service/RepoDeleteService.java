package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.entity.IndexedRepo;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.IndexStatusStore;
import com.vivek.askmyrepo.ingest.RepoRef;
import com.vivek.askmyrepo.repository.ChatMessageRepository;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RepoDeleteService {
    private static final Logger log = LoggerFactory.getLogger(RepoDeleteService.class);

    private final IndexedRepoRepository indexedRepoRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final IndexStatusStore statusStore;
    private final VectorStore vectorStore;

    public RepoDeleteService(
            IndexedRepoRepository indexedRepoRepository,
            ChatMessageRepository chatMessageRepository,
            IndexStatusStore statusStore,
            VectorStore vectorStore) {
        this.indexedRepoRepository = indexedRepoRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.statusStore = statusStore;
        this.vectorStore = vectorStore;
    }

    /**
     * Deletes a user's repository record and chat history, and removes shared index/vector
     * data when no other user retains an index for the same repository key.
     */
    @Transactional
    public void deleteRepo(String userId, RepoRef ref) {
        String key = ref.key();
        IndexedRepo repo = indexedRepoRepository.findByUserIdAndRepoKey(userId, key)
                .orElseThrow(() -> new NotFoundException("Repository not found."));

        chatMessageRepository.deleteByUserIdAndRepoKey(userId, key);
        indexedRepoRepository.delete(repo);
        indexedRepoRepository.flush();

        if (!indexedRepoRepository.existsByRepoKey(key)) {
            statusStore.delete(key);
            try {
                vectorStore.delete(new FilterExpressionBuilder().eq("repo", key).build());
            } catch (RuntimeException e) {
                log.error("Failed to delete vector chunks for repo {}", key, e);
                throw e;
            }
        }
    }
}
