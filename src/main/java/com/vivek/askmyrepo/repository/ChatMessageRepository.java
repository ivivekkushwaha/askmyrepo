package com.vivek.askmyrepo.repository;


import com.vivek.askmyrepo.entity.ChatMessage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByUserIdAndRepoKeyOrderByCreatedAtAsc(String userId, String repoKey);
}