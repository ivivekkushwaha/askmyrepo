package com.vivek.askmyrepo.service;

import com.vivek.askmyrepo.entity.IndexedRepo;
import com.vivek.askmyrepo.exception.NotFoundException;
import com.vivek.askmyrepo.ingest.IndexStatusStore;
import com.vivek.askmyrepo.ingest.RepoRef;
import com.vivek.askmyrepo.repository.ChatMessageRepository;
import com.vivek.askmyrepo.repository.IndexedRepoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RepoDeleteServiceTests {

    @Test
    void deletesMessagesRepoStatusAndVectorsWhenLastOwner() {
        IndexedRepoRepository repoRepo = mock(IndexedRepoRepository.class);
        ChatMessageRepository chatRepo = mock(ChatMessageRepository.class);
        IndexStatusStore statusStore = mock(IndexStatusStore.class);
        VectorStore vectorStore = mock(VectorStore.class);

        RepoDeleteService service = new RepoDeleteService(repoRepo, chatRepo, statusStore, vectorStore);
        IndexedRepo entity = new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "READY", 10);

        when(repoRepo.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife")).thenReturn(Optional.of(entity));
        when(repoRepo.existsByRepoKey("octocat/Spoon-Knife")).thenReturn(false);

        service.deleteRepo("42", new RepoRef("octocat", "Spoon-Knife"));

        verify(chatRepo).deleteByUserIdAndRepoKey("42", "octocat/Spoon-Knife");
        verify(repoRepo).delete(entity);
        verify(repoRepo).flush();
        verify(statusStore).delete("octocat/Spoon-Knife");
        verify(vectorStore).delete(any(Filter.Expression.class));
    }

    @Test
    void preservesSharedIndexAndVectorsWhenAnotherUserStillOwnsRepo() {
        IndexedRepoRepository repoRepo = mock(IndexedRepoRepository.class);
        ChatMessageRepository chatRepo = mock(ChatMessageRepository.class);
        IndexStatusStore statusStore = mock(IndexStatusStore.class);
        VectorStore vectorStore = mock(VectorStore.class);

        RepoDeleteService service = new RepoDeleteService(repoRepo, chatRepo, statusStore, vectorStore);
        IndexedRepo entity = new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "READY", 10);

        when(repoRepo.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife")).thenReturn(Optional.of(entity));
        when(repoRepo.existsByRepoKey("octocat/Spoon-Knife")).thenReturn(true);

        service.deleteRepo("42", new RepoRef("octocat", "Spoon-Knife"));

        verify(chatRepo).deleteByUserIdAndRepoKey("42", "octocat/Spoon-Knife");
        verify(repoRepo).delete(entity);
        verify(statusStore, never()).delete(any());
        verify(vectorStore, never()).delete(any(Filter.Expression.class));
    }

    @Test
    void throwsNotFoundWhenUserDoesNotOwnRepo() {
        IndexedRepoRepository repoRepo = mock(IndexedRepoRepository.class);
        ChatMessageRepository chatRepo = mock(ChatMessageRepository.class);
        IndexStatusStore statusStore = mock(IndexStatusStore.class);
        VectorStore vectorStore = mock(VectorStore.class);

        RepoDeleteService service = new RepoDeleteService(repoRepo, chatRepo, statusStore, vectorStore);
        when(repoRepo.findByUserIdAndRepoKey("42", "octocat/Other")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class,
                () -> service.deleteRepo("42", new RepoRef("octocat", "Other")));

        verify(chatRepo, never()).deleteByUserIdAndRepoKey(any(), any());
        verify(repoRepo, never()).delete(any());
        verify(statusStore, never()).delete(any());
        verify(vectorStore, never()).delete(any(Filter.Expression.class));
    }

    @Test
    void propagatesVectorStoreDeleteFailureSoTransactionRollsBack() {
        IndexedRepoRepository repoRepo = mock(IndexedRepoRepository.class);
        ChatMessageRepository chatRepo = mock(ChatMessageRepository.class);
        IndexStatusStore statusStore = mock(IndexStatusStore.class);
        VectorStore vectorStore = mock(VectorStore.class);

        RepoDeleteService service = new RepoDeleteService(repoRepo, chatRepo, statusStore, vectorStore);
        IndexedRepo entity = new IndexedRepo("42", "octocat/Spoon-Knife", "https://github.com/octocat/Spoon-Knife", "READY", 10);

        when(repoRepo.findByUserIdAndRepoKey("42", "octocat/Spoon-Knife")).thenReturn(Optional.of(entity));
        when(repoRepo.existsByRepoKey("octocat/Spoon-Knife")).thenReturn(false);
        doThrow(new IllegalStateException("Failed to delete documents by filter"))
                .when(vectorStore).delete(any(Filter.Expression.class));

        assertThrows(IllegalStateException.class,
                () -> service.deleteRepo("42", new RepoRef("octocat", "Spoon-Knife")));
    }
}
